package com.inventory.app.repository;

import com.inventory.app.config.DbConfig;
import com.inventory.app.model.Category;
import com.inventory.app.model.Item;
import com.inventory.app.model.StockMovement;
import com.inventory.app.model.Supplier;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class InventoryRepository {
    private static final String ITEM_SELECT = "SELECT i.id, i.sku, i.name, i.category_id, c.name AS category_name, " +
            "i.supplier_id, s.name AS supplier_name, i.quantity, i.reorder_level, i.price, i.updated_at " +
            "FROM items i LEFT JOIN categories c ON c.id = i.category_id LEFT JOIN suppliers s ON s.id = i.supplier_id ";
    private final DbConfig config;

    public InventoryRepository(DbConfig config) { this.config = config; }
    private Connection connect() throws SQLException { return DriverManager.getConnection(config.url(), config.user(), config.password()); }

    public List<Category> findCategories() throws SQLException {
        List<Category> values = new ArrayList<>();
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("SELECT id,name,description,created_at FROM categories ORDER BY name"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) values.add(new Category(rs.getInt("id"), rs.getString("name"), rs.getString("description"), local(rs, "created_at")));
        }
        return values;
    }
    public Category createCategory(String name, String description) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("INSERT INTO categories(name,description) VALUES (?,?) RETURNING id,name,description,created_at")) {
            ps.setString(1, name); ps.setString(2, description);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return new Category(rs.getInt("id"), rs.getString("name"), rs.getString("description"), local(rs, "created_at")); }
        }
    }
    public List<Supplier> findSuppliers() throws SQLException {
        List<Supplier> values = new ArrayList<>();
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("SELECT id,name,contact_email,phone,created_at FROM suppliers ORDER BY name"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) values.add(readSupplier(rs));
        }
        return values;
    }
    public Supplier createSupplier(String name, String email, String phone) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("INSERT INTO suppliers(name,contact_email,phone) VALUES (?,?,?) RETURNING id,name,contact_email,phone,created_at")) {
            ps.setString(1, name); ps.setString(2, email); ps.setString(3, phone);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return readSupplier(rs); }
        }
    }
    public List<Item> findItems() throws SQLException {
        List<Item> values = new ArrayList<>();
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(ITEM_SELECT + "ORDER BY i.id"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) values.add(readItem(rs));
        }
        return values;
    }
    public Item createItem(String sku, String name, Integer categoryId, Integer supplierId, int quantity, int reorderLevel, java.math.BigDecimal price) throws SQLException {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                int id;
                String insert = "INSERT INTO items(sku,name,category_id,supplier_id,quantity,reorder_level,price) VALUES (?,?,?,?,?,?,?) RETURNING id";
                try (PreparedStatement ps = c.prepareStatement(insert)) {
                    ps.setString(1, sku); ps.setString(2, name); setNullableId(ps, 3, categoryId); setNullableId(ps, 4, supplierId);
                    ps.setInt(5, quantity); ps.setInt(6, reorderLevel); ps.setBigDecimal(7, price);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); id = rs.getInt(1); }
                }
                if (quantity > 0) {
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO stock_movements(item_id,movement_type,quantity_change,note) VALUES (?,'IN',?,'Opening stock')")) {
                        ps.setInt(1, id); ps.setInt(2, quantity); ps.executeUpdate();
                    }
                }
                c.commit();
                return findItem(c, id);
            } catch (SQLException | RuntimeException e) { c.rollback(); throw e; }
        }
    }
    public Item updateItem(int id, String sku, String name, Integer categoryId, Integer supplierId, int reorderLevel, java.math.BigDecimal price) throws SQLException {
        String sql = "UPDATE items SET sku=?,name=?,category_id=?,supplier_id=?,reorder_level=?,price=?,updated_at=CURRENT_TIMESTAMP WHERE id=?";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, sku); ps.setString(2, name); setNullableId(ps, 3, categoryId); setNullableId(ps, 4, supplierId);
            ps.setInt(5, reorderLevel); ps.setBigDecimal(6, price); ps.setInt(7, id);
            if (ps.executeUpdate() == 0) return null;
            return findItem(c, id);
        }
    }
    public boolean deleteItem(int id) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("DELETE FROM items WHERE id=?")) { ps.setInt(1, id); return ps.executeUpdate() > 0; }
    }

    public Item recordMovement(int itemId, String type, int amount, String note) throws SQLException {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                Integer current = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT quantity FROM items WHERE id=? FOR UPDATE")) {
                    ps.setInt(1, itemId);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) current = rs.getInt(1); }
                }
                if (current == null) { c.rollback(); return null; }
                if ("OUT".equals(type) && current < amount) throw new InsufficientStockException(current);
                String update = "UPDATE items SET quantity = quantity " + ("IN".equals(type) ? "+" : "-") + " ?, updated_at=CURRENT_TIMESTAMP WHERE id=?";
                try (PreparedStatement ps = c.prepareStatement(update)) { ps.setInt(1, amount); ps.setInt(2, itemId); ps.executeUpdate(); }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO stock_movements(item_id,movement_type,quantity_change,note) VALUES (?,?,?,?)")) {
                    ps.setInt(1, itemId); ps.setString(2, type); ps.setInt(3, amount); ps.setString(4, note); ps.executeUpdate();
                }
                c.commit();
                return findItem(c, itemId);
            } catch (SQLException | RuntimeException e) { c.rollback(); throw e; }
        }
    }
    public List<StockMovement> findMovements(int limit) throws SQLException {
        List<StockMovement> values = new ArrayList<>();
        String sql = "SELECT m.id,m.item_id,i.sku,i.name AS item_name,m.movement_type,m.quantity_change,m.note,m.created_at " +
                "FROM stock_movements m JOIN items i ON i.id=m.item_id ORDER BY m.created_at DESC,m.id DESC LIMIT ?";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) values.add(new StockMovement(rs.getInt("id"), rs.getInt("item_id"), rs.getString("sku"), rs.getString("item_name"), rs.getString("movement_type"), rs.getInt("quantity_change"), rs.getString("note"), local(rs, "created_at")));
            }
        }
        return values;
    }
    private Item findItem(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(ITEM_SELECT + "WHERE i.id=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? readItem(rs) : null; }
        }
    }
    private Item readItem(ResultSet rs) throws SQLException {
        int category = rs.getInt("category_id"); Integer categoryId = rs.wasNull() ? null : category;
        int supplier = rs.getInt("supplier_id"); Integer supplierId = rs.wasNull() ? null : supplier;
        return new Item(rs.getInt("id"), rs.getString("sku"), rs.getString("name"), categoryId, rs.getString("category_name"), supplierId, rs.getString("supplier_name"), rs.getInt("quantity"), rs.getInt("reorder_level"), rs.getBigDecimal("price"), local(rs, "updated_at"));
    }
    private Supplier readSupplier(ResultSet rs) throws SQLException { return new Supplier(rs.getInt("id"), rs.getString("name"), rs.getString("contact_email"), rs.getString("phone"), local(rs, "created_at")); }
    private static Timestamp timestamp(ResultSet rs, String column) throws SQLException { return rs.getTimestamp(column); }
    private static java.time.LocalDateTime local(ResultSet rs, String column) throws SQLException { Timestamp t = timestamp(rs, column); return t == null ? null : t.toLocalDateTime(); }
    private static void setNullableId(PreparedStatement ps, int index, Integer id) throws SQLException { if (id == null) ps.setNull(index, Types.INTEGER); else ps.setInt(index, id); }

    public static class InsufficientStockException extends RuntimeException {
        private final int available;
        public InsufficientStockException(int available) { super("Not enough stock. Available quantity: " + available); this.available = available; }
        public int getAvailable() { return available; }
    }
}
