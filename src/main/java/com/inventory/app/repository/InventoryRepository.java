package com.inventory.app.repository;

import com.inventory.app.config.DbConfig;
import com.inventory.app.model.Category;
import com.inventory.app.model.Item;
import com.inventory.app.model.StockMovement;
import com.inventory.app.model.Supplier;
import com.inventory.app.security.PasswordHasher;
import com.inventory.app.security.Principal;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InventoryRepository {
    private static final String ITEM_SELECT = "SELECT i.id,i.sku,i.name,i.category_id,c.name category_name,i.supplier_id,s.name supplier_name," +
            "i.quantity,i.reorder_level,i.price,i.updated_at FROM items i " +
            "LEFT JOIN categories c ON c.id=i.category_id AND c.business_id=i.business_id " +
            "LEFT JOIN suppliers s ON s.id=i.supplier_id AND s.business_id=i.business_id ";
    private final DbConfig config;
    public InventoryRepository(DbConfig config) { this.config = config; }
    private Connection connect() throws SQLException { return DriverManager.getConnection(config.url(), config.user(), config.password()); }

    public void ensureSiteAdmin() throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM users WHERE role='SITE_ADMIN'"); ResultSet rs = ps.executeQuery()) {
            rs.next(); if (rs.getInt(1) > 0) return;
        }
        String identifier = env("SITE_ADMIN_USER", "admin@platform.local").trim().toLowerCase(java.util.Locale.ROOT);
        String username = identifier.contains("@") ? identifier.substring(0,identifier.indexOf('@')) : identifier;
        String password = System.getenv("SITE_ADMIN_PASSWORD");
        boolean generated = password == null || password.isBlank();
        if (generated) password = PasswordHasher.randomPassword();
        if(identifier.length()>150 || username.length()>80)throw new IllegalStateException("SITE_ADMIN_USER must have a login identifier of at most 150 characters and a username portion of at most 80 characters");
        if(password.length()<12)throw new IllegalStateException("SITE_ADMIN_PASSWORD must contain at least 12 characters");
        String hash = PasswordHasher.hash(password);
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("INSERT INTO users(business_id,role,username,login_identifier,full_name,password_hash) SELECT NULL,'SITE_ADMIN',?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM users WHERE role='SITE_ADMIN')")) {
            ps.setString(1, username); ps.setString(2, identifier); ps.setString(3, "Platform Administrator"); ps.setString(4, hash);
            if (ps.executeUpdate() > 0) {
                if (generated) System.out.println("Initial SITE_ADMIN login: " + identifier + " / " + password + " (set SITE_ADMIN_PASSWORD to choose your own)");
                else System.out.println("Initial SITE_ADMIN account created for " + identifier);
            }
        }
    }
    public void resetSiteAdminCredentials() throws SQLException {
        String identifier=env("SITE_ADMIN_USER","admin@platform.local").trim().toLowerCase(java.util.Locale.ROOT);
        String username=identifier.contains("@")?identifier.substring(0,identifier.indexOf('@')):identifier;
        String password=System.getenv("SITE_ADMIN_PASSWORD");
        if(password==null||password.length()<12)throw new IllegalStateException("Set SITE_ADMIN_PASSWORD in .env to a unique password with at least 12 characters before running the reset command");
        if(identifier.length()>150||username.length()>80)throw new IllegalStateException("SITE_ADMIN_USER is too long");
        try(Connection c=connect()){
            c.setAutoCommit(false);
            try{
                Integer id=null;
                try(PreparedStatement ps=c.prepareStatement("SELECT id FROM users WHERE role='SITE_ADMIN' ORDER BY id LIMIT 1 FOR UPDATE");ResultSet rs=ps.executeQuery()){if(rs.next())id=rs.getInt(1);}
                if(id==null){try(PreparedStatement ps=c.prepareStatement("INSERT INTO users(business_id,role,username,login_identifier,full_name,password_hash) VALUES (NULL,'SITE_ADMIN',?,?,'Platform Administrator',?) RETURNING id")){ps.setString(1,username);ps.setString(2,identifier);ps.setString(3,PasswordHasher.hash(password));try(ResultSet rs=ps.executeQuery()){rs.next();id=rs.getInt(1);}}}
                else try(PreparedStatement ps=c.prepareStatement("UPDATE users SET username=?,login_identifier=?,password_hash=?,is_active=TRUE WHERE id=?")){ps.setString(1,username);ps.setString(2,identifier);ps.setString(3,PasswordHasher.hash(password));ps.setInt(4,id);ps.executeUpdate();}
                log(c,null,id,"RESET_SITE_ADMIN_CREDENTIALS","user",id,"Site administrator credentials reset from server environment");
                c.commit();
                System.out.println("Site administrator credentials reset for " + identifier);
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    public Principal authenticate(String identifier, String password, String ip, String userAgent) throws SQLException {
        String canonical = identifier.trim().toLowerCase(java.util.Locale.ROOT);
        Principal principal = null; String stored = null; boolean active = false; boolean tenantActive = false;
        String sql = "SELECT u.id,u.business_id,u.role,u.username,u.login_identifier,u.full_name,u.password_hash,u.is_active," +
                "b.name business_name,b.slug business_slug,COALESCE(b.is_active,TRUE) business_active " +
                "FROM users u LEFT JOIN businesses b ON b.id=u.business_id WHERE lower(u.login_identifier)=?";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, canonical);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    principal = principal(rs); stored = rs.getString("password_hash");
                    active = rs.getBoolean("is_active"); tenantActive = rs.getBoolean("business_active");
                }
            }
        }
        boolean success = principal != null && active && tenantActive && PasswordHasher.verify(password, stored);
        Integer businessId = principal == null ? businessFromIdentifier(canonical) : principal.businessId();
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("INSERT INTO login_history(user_id,business_id,login_identifier,success,ip_address,user_agent) VALUES (?,?,?,?,?,?)")) {
            if (principal == null) ps.setNull(1, Types.INTEGER); else ps.setInt(1, principal.id());
            nullableInt(ps, 2, businessId); ps.setString(3, canonical); ps.setBoolean(4, success); ps.setString(5, clip(ip,64)); ps.setString(6, clip(userAgent,2000)); ps.executeUpdate();
        }
        return success ? principal : null;
    }
    private Integer businessFromIdentifier(String identifier) throws SQLException {
        int at = identifier.indexOf('@'); if (at < 1) return null;
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("SELECT id FROM businesses WHERE slug=?")) {
            ps.setString(1, identifier.substring(0,at)); try (ResultSet rs=ps.executeQuery()) { return rs.next()?rs.getInt(1):null; }
        }
    }
    public Principal activePrincipal(int userId) throws SQLException {
        String sql = "SELECT u.id,u.business_id,u.role,u.username,u.login_identifier,u.full_name,u.is_active,b.name business_name,b.slug business_slug,COALESCE(b.is_active,TRUE) business_active " +
                "FROM users u LEFT JOIN businesses b ON b.id=u.business_id WHERE u.id=?";
        try (Connection c=connect(); PreparedStatement ps=c.prepareStatement(sql)) {
            ps.setInt(1,userId); try(ResultSet rs=ps.executeQuery()) {
                if(!rs.next() || !rs.getBoolean("is_active") || !rs.getBoolean("business_active")) return null;
                return principal(rs);
            }
        }
    }
    private Principal principal(ResultSet rs) throws SQLException {
        int id=rs.getInt("business_id"); Integer businessId=rs.wasNull()?null:id;
        return new Principal(rs.getInt("id"),businessId,rs.getString("role"),rs.getString("username"),rs.getString("login_identifier"),rs.getString("full_name"),rs.getString("business_name"),rs.getString("business_slug"));
    }

    public Map<String,Object> overview() throws SQLException {
        Map<String,Object> result=new LinkedHashMap<>();
        try(Connection c=connect(); Statement s=c.createStatement(); ResultSet rs=s.executeQuery("SELECT (SELECT COUNT(*) FROM businesses) businesses,(SELECT COUNT(*) FROM businesses WHERE is_active) active_businesses,(SELECT COUNT(*) FROM businesses WHERE NOT is_active) suspended_businesses,(SELECT COUNT(*) FROM users WHERE is_active) active_users,(SELECT COUNT(*) FROM users WHERE role='CASHIER') cashiers,(SELECT COUNT(*) FROM items) items")) { rs.next(); result.put("businesses",rs.getLong("businesses")); result.put("activeBusinesses",rs.getLong("active_businesses")); result.put("suspendedBusinesses",rs.getLong("suspended_businesses")); result.put("activeUsers",rs.getLong("active_users")); result.put("cashiers",rs.getLong("cashiers")); result.put("items",rs.getLong("items")); }
        return result;
    }
    public Map<String,Object> businessOverview(int businessId) throws SQLException {
        String sql="SELECT COUNT(*) total_skus,COALESCE(SUM(quantity),0) stock_units,COUNT(*) FILTER (WHERE quantity<=reorder_level) low_stock,COALESCE(SUM(quantity*price),0) inventory_value,(SELECT COUNT(*) FROM users WHERE business_id=? AND role='CASHIER' AND is_active) active_cashiers FROM items WHERE business_id=?";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){rs.next();return row(rs);}}
    }
    public Map<String,Object> cashierOverview(int businessId,int userId) throws SQLException {
        String sql="SELECT (SELECT COUNT(*) FROM stock_movements WHERE business_id=? AND performed_by=? AND created_at::date=CURRENT_DATE) today_movements,(SELECT COUNT(*) FROM items WHERE business_id=? AND quantity<=reorder_level) low_stock,(SELECT COUNT(*) FROM stock_movements WHERE business_id=? AND performed_by=?) personal_movements";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);ps.setInt(2,userId);ps.setInt(3,businessId);ps.setInt(4,businessId);ps.setInt(5,userId);try(ResultSet rs=ps.executeQuery()){rs.next();return row(rs);}}
    }
    public Map<String,Object> cashierSummary(int businessId,int userId) throws SQLException {
        String sql="SELECT COUNT(*) FILTER (WHERE movement_type='IN') movements_in,COUNT(*) FILTER (WHERE movement_type='OUT') movements_out,COALESCE(SUM(quantity_change) FILTER (WHERE movement_type='IN'),0) units_in,COALESCE(SUM(quantity_change) FILTER (WHERE movement_type='OUT'),0) units_out FROM stock_movements WHERE business_id=? AND performed_by=? AND created_at::date=CURRENT_DATE";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);ps.setInt(2,userId);try(ResultSet rs=ps.executeQuery()){rs.next();return row(rs);}}
    }
    public List<Map<String,Object>> cashierActivity(int businessId,int userId,int limit) throws SQLException {
        String sql="SELECT a.action,a.entity_type,a.entity_id,a.details,a.created_at FROM activity_logs a WHERE a.business_id=? AND a.user_id=? ORDER BY a.created_at DESC,a.id DESC LIMIT ?";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);ps.setInt(2,userId);ps.setInt(3,limit);try(ResultSet rs=ps.executeQuery()){List<Map<String,Object>> rows=new ArrayList<>();while(rs.next())rows.add(row(rs));return rows;}}
    }
    public List<Map<String,Object>> cashierReport(int businessId) throws SQLException {
        String sql="SELECT u.id user_id,u.full_name,u.login_identifier,COUNT(m.id) movement_count,COUNT(m.id) FILTER (WHERE m.movement_type='IN') movements_in,COUNT(m.id) FILTER (WHERE m.movement_type='OUT') movements_out,COALESCE(SUM(m.quantity_change) FILTER (WHERE m.movement_type='IN'),0) units_in,COALESCE(SUM(m.quantity_change) FILTER (WHERE m.movement_type='OUT'),0) units_out,MAX(m.created_at) last_activity,(SELECT COUNT(*) FROM activity_logs a WHERE a.business_id=? AND a.user_id=u.id) actions_performed,(SELECT a.action FROM activity_logs a WHERE a.business_id=? AND a.user_id=u.id ORDER BY a.created_at DESC,a.id DESC LIMIT 1) recent_action FROM users u LEFT JOIN stock_movements m ON m.performed_by=u.id AND m.business_id=u.business_id WHERE u.business_id=? AND u.role='CASHIER' GROUP BY u.id,u.full_name,u.login_identifier ORDER BY u.full_name";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);ps.setInt(2,businessId);ps.setInt(3,businessId);try(ResultSet rs=ps.executeQuery()){List<Map<String,Object>> rows=new ArrayList<>();while(rs.next())rows.add(row(rs));return rows;}}
    }
    public List<Map<String,Object>> businesses() throws SQLException {
        return query("SELECT id,name,slug,is_active,created_at FROM businesses ORDER BY created_at DESC",null);
    }
    public Map<String,Object> createBusiness(String name,String slug,int actor) throws SQLException {
        try(Connection c=connect()) {
            int id;
            try(PreparedStatement ps=c.prepareStatement("INSERT INTO businesses(name,slug) VALUES (?,?) RETURNING id")) { ps.setString(1,name);ps.setString(2,slug);try(ResultSet rs=ps.executeQuery()){rs.next();id=rs.getInt(1);} }
            log(c,null,actor,"CREATE_BUSINESS","business",id,"Created business " + name);
            return one(c,"SELECT id,name,slug,is_active,created_at FROM businesses WHERE id=?",id);
        }
    }
    public Map<String,Object> signupBusinessAdmin(String businessName,String slug,String fullName,String username,String identifier,String password) throws SQLException {
        try(Connection c=connect()){
            c.setAutoCommit(false);
            try{
                int businessId;
                try(PreparedStatement ps=c.prepareStatement("INSERT INTO businesses(name,slug) VALUES (?,?) RETURNING id")){ps.setString(1,businessName);ps.setString(2,slug);try(ResultSet rs=ps.executeQuery()){rs.next();businessId=rs.getInt(1);}}
                int userId;
                try(PreparedStatement ps=c.prepareStatement("INSERT INTO users(business_id,role,username,login_identifier,full_name,password_hash) VALUES (?,'BUSINESS_ADMIN',?,?,?,?) RETURNING id")){ps.setInt(1,businessId);ps.setString(2,username);ps.setString(3,identifier);ps.setString(4,fullName);ps.setString(5,PasswordHasher.hash(password));try(ResultSet rs=ps.executeQuery()){rs.next();userId=rs.getInt(1);}}
                log(c,businessId,userId,"SIGNUP_BUSINESS","business",businessId,"Business workspace created through public signup");
                c.commit();
                return one(c,"SELECT u.id,u.business_id,u.role,u.username,u.login_identifier,u.full_name,u.is_active,b.name business_name,b.slug business_slug,b.is_active business_active FROM users u JOIN businesses b ON b.id=u.business_id WHERE u.id=?",userId);
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    public boolean setBusinessActive(int businessId,boolean active,int actor) throws SQLException {
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("UPDATE businesses SET is_active=? WHERE id=?")) {
            ps.setBoolean(1,active);ps.setInt(2,businessId);if(ps.executeUpdate()==0)return false;
            log(c,businessId,actor,active?"ACTIVATE_BUSINESS":"SUSPEND_BUSINESS","business",businessId,"Business active set to " + active);return true;
        }
    }
    public List<Map<String,Object>> businessAdmins(int businessId) throws SQLException {
        return query("SELECT id,business_id,role,username,login_identifier,full_name,is_active,created_at FROM users WHERE business_id=? AND role='BUSINESS_ADMIN' ORDER BY id",businessId);
    }
    public Map<String,Object> createBusinessAdmin(int businessId,String username,String identifier,String fullName,String password,int actor) throws SQLException {
        return createUser(businessId,"BUSINESS_ADMIN",username,identifier,fullName,password,actor,"CREATE_BUSINESS_ADMIN");
    }
    public List<Map<String,Object>> cashiers(int businessId) throws SQLException {
        return query("SELECT id,business_id,role,username,login_identifier,full_name,is_active,created_at FROM users WHERE business_id=? AND role='CASHIER' ORDER BY full_name",businessId);
    }
    public Map<String,Object> createCashier(int businessId,String username,String fullName,String password,int actor) throws SQLException {
        String slug;
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("SELECT slug FROM businesses WHERE id=? AND is_active")) { ps.setInt(1,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new NotFoundException("Business not found or inactive");slug=rs.getString(1);} }
        String clean=username.trim().toLowerCase(java.util.Locale.ROOT);
        if(!clean.matches("[a-z0-9][a-z0-9._-]{0,79}"))throw new IllegalArgumentException("Cashier username must use letters, numbers, dots, underscores, or hyphens");
        return createUser(businessId,"CASHIER",clean,slug+"@"+clean,fullName,password,actor,"CREATE_CASHIER");
    }
    private Map<String,Object> createUser(int businessId,String role,String username,String identifier,String fullName,String password,int actor,String action) throws SQLException {
        try(Connection c=connect()) {
            int id;
            String sql="INSERT INTO users(business_id,role,username,login_identifier,full_name,password_hash,created_by) SELECT id,?,?,?,?,?,? FROM businesses WHERE id=? AND is_active RETURNING id";
            try(PreparedStatement ps=c.prepareStatement(sql)) { ps.setString(1,role);ps.setString(2,username.trim());ps.setString(3,identifier.trim().toLowerCase(java.util.Locale.ROOT));ps.setString(4,fullName.trim());ps.setString(5,PasswordHasher.hash(password));ps.setInt(6,actor);ps.setInt(7,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new NotFoundException("Business not found or inactive");id=rs.getInt(1);} }
            log(c,businessId,actor,action,"user",id,"Created " + role + " " + identifier);
            return one(c,"SELECT id,business_id,role,username,login_identifier,full_name,is_active,created_at FROM users WHERE id=?",id);
        }
    }
    public boolean setUserActive(int businessId,int userId,boolean active,int actor,String expectedRole) throws SQLException {
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("UPDATE users SET is_active=? WHERE id=? AND business_id=? AND role=?")) {
            ps.setBoolean(1,active);ps.setInt(2,userId);ps.setInt(3,businessId);ps.setString(4,expectedRole);if(ps.executeUpdate()==0)return false;
            log(c,businessId,actor,active?"ACTIVATE_USER":"DISABLE_"+expectedRole,"user",userId,"User active set to " + active);return true;
        }
    }
    public boolean resetUserPassword(int businessId,int userId,String password,int actor,String expectedRole) throws SQLException {
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("UPDATE users SET password_hash=? WHERE id=? AND business_id=? AND role=?")) {
            ps.setString(1,PasswordHasher.hash(password));ps.setInt(2,userId);ps.setInt(3,businessId);ps.setString(4,expectedRole);if(ps.executeUpdate()==0)return false;
            log(c,businessId,actor,"RESET_PASSWORD","user",userId,"Password reset for " + expectedRole);return true;
        }
    }

    public List<Map<String,Object>> loginHistory(Integer businessId,int limit) throws SQLException {
        String sql="SELECT l.id,l.user_id,l.business_id,l.login_identifier,l.success,l.ip_address,l.user_agent,l.logged_in_at,u.full_name,u.role,b.name business_name FROM login_history l LEFT JOIN users u ON u.id=l.user_id LEFT JOIN businesses b ON b.id=l.business_id";
        return queryScoped(sql,businessId,"l.business_id",limit,"l.logged_in_at DESC,l.id DESC");
    }
    public List<Map<String,Object>> activityLogs(Integer businessId,int limit) throws SQLException {
        String sql="SELECT a.id,a.business_id,a.user_id,a.action,a.entity_type,a.entity_id,a.details,a.created_at,u.full_name,u.role,b.name business_name FROM activity_logs a LEFT JOIN users u ON u.id=a.user_id LEFT JOIN businesses b ON b.id=a.business_id";
        return queryScoped(sql,businessId,"a.business_id",limit,"a.created_at DESC,a.id DESC");
    }

    public List<Category> findCategories(int businessId) throws SQLException {
        List<Category> values=new ArrayList<>();
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("SELECT id,name,description,created_at FROM categories WHERE business_id=? ORDER BY name")){ps.setInt(1,businessId);try(ResultSet rs=ps.executeQuery()){while(rs.next())values.add(new Category(rs.getInt("id"),rs.getString("name"),rs.getString("description"),local(rs,"created_at")));}}
        return values;
    }
    public Category createCategory(int businessId,String name,String description,int actor) throws SQLException {
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("INSERT INTO categories(business_id,name,description) VALUES (?,?,?) RETURNING id,name,description,created_at")){ps.setInt(1,businessId);ps.setString(2,name);ps.setString(3,description);try(ResultSet rs=ps.executeQuery()){rs.next();Category value=new Category(rs.getInt(1),rs.getString(2),rs.getString(3),local(rs,"created_at"));log(c,businessId,actor,"CREATE_CATEGORY","category",value.id(),"Created category " + name);return value;}}
    }
    public Category updateCategory(int businessId,int id,String name,String description,int actor)throws SQLException{
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("UPDATE categories SET name=?,description=? WHERE id=? AND business_id=? RETURNING id,name,description,created_at")){ps.setString(1,name);ps.setString(2,description);ps.setInt(3,id);ps.setInt(4,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())return null;Category value=new Category(rs.getInt(1),rs.getString(2),rs.getString(3),local(rs,"created_at"));log(c,businessId,actor,"UPDATE_CATEGORY","category",id,"Updated category " + name);return value;}}
    }
    public boolean deleteCategory(int businessId,int id,int actor)throws SQLException{return deleteDirectoryEntry(businessId,id,actor,"categories","category","DELETE_CATEGORY");}
    public List<Supplier> findSuppliers(int businessId) throws SQLException {
        List<Supplier> values=new ArrayList<>();
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("SELECT id,name,contact_email,phone,created_at FROM suppliers WHERE business_id=? ORDER BY name")){ps.setInt(1,businessId);try(ResultSet rs=ps.executeQuery()){while(rs.next())values.add(new Supplier(rs.getInt("id"),rs.getString("name"),rs.getString("contact_email"),rs.getString("phone"),local(rs,"created_at")));}}
        return values;
    }
    public Supplier createSupplier(int businessId,String name,String email,String phone,int actor) throws SQLException {
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("INSERT INTO suppliers(business_id,name,contact_email,phone) VALUES (?,?,?,?) RETURNING id,name,contact_email,phone,created_at")){ps.setInt(1,businessId);ps.setString(2,name);ps.setString(3,email);ps.setString(4,phone);try(ResultSet rs=ps.executeQuery()){rs.next();Supplier value=new Supplier(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),local(rs,"created_at"));log(c,businessId,actor,"CREATE_SUPPLIER","supplier",value.id(),"Created supplier " + name);return value;}}
    }
    public Supplier updateSupplier(int businessId,int id,String name,String email,String phone,int actor)throws SQLException{
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement("UPDATE suppliers SET name=?,contact_email=?,phone=? WHERE id=? AND business_id=? RETURNING id,name,contact_email,phone,created_at")){ps.setString(1,name);ps.setString(2,email);ps.setString(3,phone);ps.setInt(4,id);ps.setInt(5,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())return null;Supplier value=new Supplier(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),local(rs,"created_at"));log(c,businessId,actor,"UPDATE_SUPPLIER","supplier",id,"Updated supplier " + name);return value;}}
    }
    public boolean deleteSupplier(int businessId,int id,int actor)throws SQLException{return deleteDirectoryEntry(businessId,id,actor,"suppliers","supplier","DELETE_SUPPLIER");}
    public List<Item> findItems(int businessId) throws SQLException {
        List<Item> values=new ArrayList<>();
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(ITEM_SELECT+"WHERE i.business_id=? ORDER BY i.id")){ps.setInt(1,businessId);try(ResultSet rs=ps.executeQuery()){while(rs.next())values.add(readItem(rs));}}
        return values;
    }
    public Item createItem(int businessId,String sku,String name,Integer categoryId,Integer supplierId,int quantity,int reorder,BigDecimal price,int actor) throws SQLException {
        try(Connection c=connect()) { c.setAutoCommit(false); try {
            assertRelations(c,businessId,categoryId,supplierId);
            int id;try(PreparedStatement ps=c.prepareStatement("INSERT INTO items(business_id,sku,name,category_id,supplier_id,quantity,reorder_level,price) VALUES (?,?,?,?,?,?,?,?) RETURNING id")){ps.setInt(1,businessId);ps.setString(2,sku);ps.setString(3,name);nullableInt(ps,4,categoryId);nullableInt(ps,5,supplierId);ps.setInt(6,quantity);ps.setInt(7,reorder);ps.setBigDecimal(8,price);try(ResultSet rs=ps.executeQuery()){rs.next();id=rs.getInt(1);}}
            if(quantity>0) {try(PreparedStatement ps=c.prepareStatement("INSERT INTO stock_movements(business_id,item_id,performed_by,movement_type,quantity_change,note) VALUES (?,?,?,'IN',?,'Opening stock')")){ps.setInt(1,businessId);ps.setInt(2,id);ps.setInt(3,actor);ps.setInt(4,quantity);ps.executeUpdate();} log(c,businessId,actor,"STOCK_IN","item",id,"Opening stock: " + quantity);}
            log(c,businessId,actor,"CREATE_ITEM","item",id,"Created item " + sku);
            c.commit();return findItem(c,businessId,id);
        } catch(SQLException|RuntimeException e){c.rollback();throw e;} }
    }
    public Item updateItem(int businessId,int id,String sku,String name,Integer categoryId,Integer supplierId,int reorder,BigDecimal price,int actor) throws SQLException {
        try(Connection c=connect()) { c.setAutoCommit(false);try {
            assertRelations(c,businessId,categoryId,supplierId);
            try(PreparedStatement ps=c.prepareStatement("UPDATE items SET sku=?,name=?,category_id=?,supplier_id=?,reorder_level=?,price=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND business_id=?")){ps.setString(1,sku);ps.setString(2,name);nullableInt(ps,3,categoryId);nullableInt(ps,4,supplierId);ps.setInt(5,reorder);ps.setBigDecimal(6,price);ps.setInt(7,id);ps.setInt(8,businessId);if(ps.executeUpdate()==0){c.rollback();return null;}}
            log(c,businessId,actor,"UPDATE_ITEM","item",id,"Updated item " + sku);c.commit();return findItem(c,businessId,id);
        }catch(SQLException|RuntimeException e){c.rollback();throw e;} }
    }
    public boolean deleteItem(int businessId,int id,int actor) throws SQLException {
        try(Connection c=connect()){c.setAutoCommit(false);try {
            String sku=null;try(PreparedStatement ps=c.prepareStatement("SELECT sku FROM items WHERE id=? AND business_id=? FOR UPDATE")){ps.setInt(1,id);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){if(rs.next())sku=rs.getString(1);}}
            if(sku==null){c.rollback();return false;}log(c,businessId,actor,"DELETE_ITEM","item",id,"Deleted item " + sku);
            try(PreparedStatement ps=c.prepareStatement("DELETE FROM items WHERE id=? AND business_id=?")){ps.setInt(1,id);ps.setInt(2,businessId);ps.executeUpdate();}c.commit();return true;
        }catch(SQLException|RuntimeException e){c.rollback();throw e;}}
    }
    public Item recordMovement(int businessId,int itemId,String type,int amount,String note,String paymentMethod,String paymentReference,String personName,int actor) throws SQLException {
        try(Connection c=connect()){c.setAutoCommit(false);try {
            Integer current=null;try(PreparedStatement ps=c.prepareStatement("SELECT quantity FROM items WHERE id=? AND business_id=? FOR UPDATE")){ps.setInt(1,itemId);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){if(rs.next())current=rs.getInt(1);}}
            if(current==null){c.rollback();return null;}if("OUT".equals(type)&&current<amount)throw new InsufficientStockException(current);
            String op="IN".equals(type)?"+":"-";try(PreparedStatement ps=c.prepareStatement("UPDATE items SET quantity=quantity "+op+" ?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND business_id=?")){ps.setInt(1,amount);ps.setInt(2,itemId);ps.setInt(3,businessId);ps.executeUpdate();}
            try(PreparedStatement ps=c.prepareStatement("INSERT INTO stock_movements(business_id,item_id,performed_by,movement_type,quantity_change,note,payment_method,payment_reference,person_name) VALUES (?,?,?,?,?,?,?,?,?)")){ps.setInt(1,businessId);ps.setInt(2,itemId);ps.setInt(3,actor);ps.setString(4,type);ps.setInt(5,amount);ps.setString(6,note);ps.setString(7,paymentMethod);ps.setString(8,paymentReference);ps.setString(9,personName);ps.executeUpdate();}
            String details=type+" quantity "+amount+(personName==null?"":"; person: "+personName)+(paymentMethod==null?"":"; payment: "+paymentMethod)+(paymentReference==null?"":"; reference: "+paymentReference)+(note==null?"":"; "+note);
            log(c,businessId,actor,"STOCK_"+type,"item",itemId,details);c.commit();return findItem(c,businessId,itemId);
        }catch(SQLException|RuntimeException e){c.rollback();throw e;}}
    }
    public List<StockMovement> findMovements(int businessId,int limit) throws SQLException {
        return findMovements(businessId,limit,null);
    }
    public List<StockMovement> findMovements(int businessId,int limit,Integer performedBy) throws SQLException {
        List<StockMovement> values=new ArrayList<>();String sql="SELECT m.id,m.item_id,i.sku,i.name item_name,m.movement_type,m.quantity_change,m.note,m.payment_method,m.payment_reference,m.person_name,m.created_at FROM stock_movements m JOIN items i ON i.id=m.item_id AND i.business_id=m.business_id WHERE m.business_id=?"+(performedBy==null?"":" AND m.performed_by=?")+" ORDER BY m.created_at DESC,m.id DESC LIMIT ?";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,businessId);int n=2;if(performedBy!=null)ps.setInt(n++,performedBy);ps.setInt(n,limit);try(ResultSet rs=ps.executeQuery()){while(rs.next())values.add(new StockMovement(rs.getInt("id"),rs.getInt("item_id"),rs.getString("sku"),rs.getString("item_name"),rs.getString("movement_type"),rs.getInt("quantity_change"),rs.getString("note"),rs.getString("payment_method"),rs.getString("payment_reference"),rs.getString("person_name"),local(rs,"created_at")));}}
        return values;
    }

    private Item findItem(Connection c,int businessId,int id)throws SQLException{try(PreparedStatement ps=c.prepareStatement(ITEM_SELECT+"WHERE i.business_id=? AND i.id=?")){ps.setInt(1,businessId);ps.setInt(2,id);try(ResultSet rs=ps.executeQuery()){return rs.next()?readItem(rs):null;}}}
    private boolean deleteDirectoryEntry(int businessId,int id,int actor,String table,String entity,String action)throws SQLException{
        // Table and action names come only from the fixed call sites above.
        try(Connection c=connect()){c.setAutoCommit(false);try {
            String name=null;try(PreparedStatement ps=c.prepareStatement("SELECT name FROM "+table+" WHERE id=? AND business_id=? FOR UPDATE")){ps.setInt(1,id);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){if(rs.next())name=rs.getString(1);}}
            if(name==null){c.rollback();return false;}log(c,businessId,actor,action,entity,id,"Deleted "+entity+" "+name);
            try(PreparedStatement ps=c.prepareStatement("DELETE FROM "+table+" WHERE id=? AND business_id=?")){ps.setInt(1,id);ps.setInt(2,businessId);ps.executeUpdate();}c.commit();return true;
        }catch(SQLException|RuntimeException e){c.rollback();throw e;}}
    }
    private Item readItem(ResultSet rs)throws SQLException{int cat=rs.getInt("category_id");Integer category=rs.wasNull()?null:cat;int sup=rs.getInt("supplier_id");Integer supplier=rs.wasNull()?null:sup;return new Item(rs.getInt("id"),rs.getString("sku"),rs.getString("name"),category,rs.getString("category_name"),supplier,rs.getString("supplier_name"),rs.getInt("quantity"),rs.getInt("reorder_level"),rs.getBigDecimal("price"),local(rs,"updated_at"));}
    private void assertRelations(Connection c,int businessId,Integer categoryId,Integer supplierId)throws SQLException{
        if(categoryId!=null)try(PreparedStatement ps=c.prepareStatement("SELECT 1 FROM categories WHERE id=? AND business_id=?")){ps.setInt(1,categoryId);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new NotFoundException("Category not found in this business");}}
        if(supplierId!=null)try(PreparedStatement ps=c.prepareStatement("SELECT 1 FROM suppliers WHERE id=? AND business_id=?")){ps.setInt(1,supplierId);ps.setInt(2,businessId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new NotFoundException("Supplier not found in this business");}}
    }
    private static void log(Connection c,Integer businessId,int userId,String action,String entity,int entityId,String details)throws SQLException{try(PreparedStatement ps=c.prepareStatement("INSERT INTO activity_logs(business_id,user_id,action,entity_type,entity_id,details) VALUES (?,?,?,?,?,?)")){nullableInt(ps,1,businessId);ps.setInt(2,userId);ps.setString(3,action);ps.setString(4,entity);ps.setInt(5,entityId);ps.setString(6,details);ps.executeUpdate();}}
    private static Integer nullableInt(ResultSet rs,String column)throws SQLException{int v=rs.getInt(column);return rs.wasNull()?null:v;}
    private static void nullableInt(PreparedStatement ps,int i,Integer v)throws SQLException{if(v==null)ps.setNull(i,Types.INTEGER);else ps.setInt(i,v);}
    private static LocalDateTime local(ResultSet rs,String col)throws SQLException{Timestamp t=rs.getTimestamp(col);return t==null?null:t.toLocalDateTime();}
    private static String clip(String s,int max){return s==null?null:s.substring(0,Math.min(s.length(),max));}
    private static String env(String key,String fallback){String v=System.getenv(key);return v==null||v.isBlank()?fallback:v;}
    private List<Map<String,Object>> query(String sql,Integer param)throws SQLException{try(Connection c=connect()){return query(c,sql,param);}}
    private List<Map<String,Object>> query(Connection c,String sql,Integer param)throws SQLException{try(PreparedStatement ps=c.prepareStatement(sql)){if(param!=null)ps.setInt(1,param);try(ResultSet rs=ps.executeQuery()){List<Map<String,Object>> rows=new ArrayList<>();while(rs.next())rows.add(row(rs));return rows;}}}
    private Map<String,Object> one(Connection c,String sql,int id)throws SQLException{try(PreparedStatement ps=c.prepareStatement(sql)){ps.setInt(1,id);try(ResultSet rs=ps.executeQuery()){rs.next();return row(rs);}}}
    private static Map<String,Object> row(ResultSet rs)throws SQLException{Map<String,Object> row=new LinkedHashMap<>();ResultSetMetaData md=rs.getMetaData();for(int i=1;i<=md.getColumnCount();i++){Object value=rs.getObject(i);if(value instanceof Timestamp ts)value=ts.toLocalDateTime();row.put(md.getColumnLabel(i),value);}return row;}
    private List<Map<String,Object>> queryScoped(String base,Integer businessId,String businessColumn,int limit,String order)throws SQLException{
        String sql=base+(businessId==null?"":" WHERE "+businessColumn+"=?")+" ORDER BY "+order+" LIMIT ?";
        try(Connection c=connect();PreparedStatement ps=c.prepareStatement(sql)){int n=1;if(businessId!=null)ps.setInt(n++,businessId);ps.setInt(n,limit);try(ResultSet rs=ps.executeQuery()){List<Map<String,Object>> rows=new ArrayList<>();while(rs.next())rows.add(row(rs));return rows;}}
    }
    public static class InsufficientStockException extends RuntimeException{private final int available;public InsufficientStockException(int n){super("Not enough stock. Available quantity: "+n);available=n;}public int getAvailable(){return available;}}
    public static class NotFoundException extends RuntimeException{public NotFoundException(String m){super(m);}}
}
