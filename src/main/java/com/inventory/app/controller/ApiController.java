package com.inventory.app.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.app.repository.InventoryRepository;
import com.inventory.app.repository.InventoryRepository.InsufficientStockException;
import com.inventory.app.repository.InventoryRepository.NotFoundException;
import com.inventory.app.security.Principal;
import com.inventory.app.security.SessionManager;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Map;

public class ApiController implements HttpHandler {
    private final InventoryRepository repository;
    private final ObjectMapper mapper;
    private final SessionManager sessions;
    public ApiController(InventoryRepository repository,ObjectMapper mapper,SessionManager sessions){this.repository=repository;this.mapper=mapper;this.sessions=sessions;}

    @Override public void handle(HttpExchange exchange)throws IOException{
        try{
            String path=exchange.getRequestURI().getPath(),method=exchange.getRequestMethod();
            if(path.equals("/api/auth/login")&&method.equals("POST")){login(exchange);return;}
            if(path.equals("/api/auth/signup")&&method.equals("POST")){signup(exchange);return;}
            if(path.equals("/api/auth/logout")&&method.equals("POST")){sessions.remove(exchange);sessions.clearCookie(exchange);send(exchange,200,Map.of("message","Signed out"));return;}
            Principal session=sessions.get(exchange);
            if(path.equals("/api/auth/me")&&method.equals("GET")){if(session==null){send(exchange,401,Map.of("error","Sign in required"));return;}Principal current=repository.activePrincipal(session.id());if(current==null){sessions.remove(exchange);sessions.clearCookie(exchange);send(exchange,401,Map.of("error","Account is inactive"));return;}send(exchange,200,current);return;}
            if(session==null){send(exchange,401,Map.of("error","Sign in required"));return;}
            Principal user=repository.activePrincipal(session.id());
            if(user==null){sessions.remove(exchange);sessions.clearCookie(exchange);send(exchange,401,Map.of("error","Account or business is inactive"));return;}
            if(path.startsWith("/api/admin/")){requireRole(user,"SITE_ADMIN");admin(exchange,user,path,method);return;}
            if(path.startsWith("/api/business/")){requireRole(user,"BUSINESS_ADMIN");business(exchange,user,path,method);return;}
            if(path.startsWith("/api/cashier/")){requireRole(user,"CASHIER");cashier(exchange,user,path,method);return;}
            inventory(exchange,user,path,method);
        }catch(BadRequest e){send(exchange,400,Map.of("error",e.getMessage()));}
        catch(Forbidden e){send(exchange,403,Map.of("error",e.getMessage()));}
        catch(NotFoundException e){send(exchange,404,Map.of("error",e.getMessage()));}
        catch(InsufficientStockException e){send(exchange,400,Map.of("error",e.getMessage(),"available",e.getAvailable()));}
        catch(JsonProcessingException e){send(exchange,400,Map.of("error","Request body must contain valid JSON"));}
        catch(SQLException e){String state=e.getSQLState();if("23505".equals(state)&&exchange.getRequestURI().getPath().equals("/api/auth/signup"))send(exchange,400,Map.of("error","That business URL or admin login is already in use. Choose a different one."));else if("23505".equals(state))send(exchange,400,Map.of("error","A business, login, SKU, or category name already exists"));else if("23503".equals(state))send(exchange,400,Map.of("error","A referenced record does not exist"));else if("23514".equals(state))send(exchange,400,Map.of("error","Submitted values violate an inventory rule"));else if("42703".equals(state)||"42P01".equals(state)){System.err.println("Database schema is behind the application. Apply schema.sql. SQLSTATE="+state);send(exchange,500,Map.of("error","The inventory database needs the latest schema. Apply schema.sql, then restart the app."));}else{e.printStackTrace(System.err);send(exchange,500,Map.of("error","Database error"));}}
        catch(Exception e){e.printStackTrace(System.err);send(exchange,500,Map.of("error","Server error"));}
        finally{exchange.close();}
    }

    private void login(HttpExchange x)throws IOException,SQLException{
        JsonNode body=body(x);String identifier=requiredText(body,"identifier",150),password=requiredText(body,"password",500);
        String forwarded=x.getRequestHeaders().getFirst("X-Forwarded-For");String ip=forwarded==null?x.getRemoteAddress().getAddress().getHostAddress():forwarded.split(",")[0].trim();
        Principal principal=repository.authenticate(identifier,password,ip,x.getRequestHeaders().getFirst("User-Agent"));
        if(principal==null){send(x,401,Map.of("error","Sign-in failed. Check your login ID and password, or ask an administrator to confirm the account is active."));return;}
        sessions.setCookie(x,sessions.create(principal));send(x,200,principal);
    }
    private void signup(HttpExchange x)throws IOException,SQLException{
        JsonNode b=body(x);
        String businessName=requiredText(b,"businessName",120);
        String slug=requiredText(b,"businessSlug",60).toLowerCase(java.util.Locale.ROOT);
        if(!slug.matches("[a-z0-9]+(?:[a-z0-9-]*[a-z0-9])?"))throw new BadRequest("Business URL must use lowercase letters, numbers, and interior hyphens");
        String fullName=requiredText(b,"fullName",120);
        String identifier=requiredText(b,"identifier",150).toLowerCase(java.util.Locale.ROOT);
        String password=strongPassword(b);
        if(identifier.contains("@")&&!identifier.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))throw new BadRequest("Enter a valid email address or use a username without @");
        String username=identifier.contains("@")?identifier.substring(0,identifier.indexOf('@')):identifier;
        if(username.length()>80)throw new BadRequest("The username portion of the login must be at most 80 characters");
        Map<String,Object> user=repository.signupBusinessAdmin(businessName,slug,fullName,username,identifier,password);
        Principal principal=new Principal(((Number)user.get("id")).intValue(),((Number)user.get("business_id")).intValue(),"BUSINESS_ADMIN",(String)user.get("username"),(String)user.get("login_identifier"),(String)user.get("full_name"),(String)user.get("business_name"),(String)user.get("business_slug"));
        sessions.setCookie(x,sessions.create(principal));send(x,201,principal);
    }
    private void admin(HttpExchange x,Principal user,String path,String method)throws IOException,SQLException{
        if(path.equals("/api/admin/overview")&&method.equals("GET")){send(x,200,repository.overview());return;}
        if(path.equals("/api/admin/businesses")){
            if(method.equals("GET")){send(x,200,repository.businesses());return;}
            if(method.equals("POST")){JsonNode b=body(x);String name=requiredText(b,"name",120),slug=requiredText(b,"slug",60).toLowerCase(java.util.Locale.ROOT);if(!slug.matches("[a-z0-9]+(?:[a-z0-9-]*[a-z0-9])?"))throw new BadRequest("Slug must use lowercase letters, numbers, and interior hyphens");send(x,201,repository.createBusiness(name,slug,user.id()));return;}
        }
        String[] p=path.split("/");
        if(p.length==6&&p[3].equals("businesses")&&p[5].equals("status")&&method.equals("PATCH")){int id=id(p[4]);boolean active=requiredBoolean(body(x),"active");if(!repository.setBusinessActive(id,active,user.id()))notFound(x,"Business");else send(x,200,Map.of("active",active));return;}
        if(p.length==6&&p[3].equals("businesses")&&p[5].equals("admins")){
            int businessId=id(p[4]);if(method.equals("GET")){send(x,200,repository.businessAdmins(businessId));return;}
            if(method.equals("POST")){JsonNode b=body(x);String full=requiredText(b,"fullName",120),identifier=requiredText(b,"loginIdentifier",150).toLowerCase(java.util.Locale.ROOT),username=optionalText(b,"username",80);if(username==null)username=identifier;if(username.length()>80)throw new BadRequest("Username must be at most 80 characters");String password=strongPassword(b);send(x,201,repository.createBusinessAdmin(businessId,username,identifier,full,password,user.id()));return;}
        }
        if(p.length==8&&p[3].equals("businesses")&&p[5].equals("admins")&&p[7].equals("status")&&method.equals("PATCH")){int bid=id(p[4]),uid=id(p[6]);boolean active=requiredBoolean(body(x),"active");if(!repository.setUserActive(bid,uid,active,user.id(),"BUSINESS_ADMIN"))notFound(x,"Business administrator");else send(x,200,Map.of("active",active));return;}
        if(p.length==8&&p[3].equals("businesses")&&p[5].equals("admins")&&p[7].equals("reset-password")&&method.equals("POST")){int bid=id(p[4]),uid=id(p[6]);String password=strongPassword(body(x));if(!repository.resetUserPassword(bid,uid,password,user.id(),"BUSINESS_ADMIN"))notFound(x,"Business administrator");else send(x,200,Map.of("message","Password reset"));return;}
        if((path.equals("/api/admin/login-history")||path.equals("/api/admin/logins"))&&method.equals("GET")){send(x,200,repository.loginHistory(null,limit(x)));return;}
        if((path.equals("/api/admin/activity")||path.equals("/api/admin/activities"))&&method.equals("GET")){send(x,200,repository.activityLogs(null,limit(x)));return;}
        send(x,404,Map.of("error","Admin route not found"));
    }
    private void business(HttpExchange x,Principal user,String path,String method)throws IOException,SQLException{
        if(user.businessId()==null)throw new Forbidden("This account has no business workspace");int bid=user.businessId();String[] p=path.split("/");
        if(path.equals("/api/business/overview")&&method.equals("GET")){send(x,200,repository.businessOverview(bid));return;}
        if(path.equals("/api/business/reports/cashiers")&&method.equals("GET")){send(x,200,repository.cashierReport(bid));return;}
        if(path.equals("/api/business/cashiers")){
            if(method.equals("GET")){send(x,200,repository.cashiers(bid));return;}
            if(method.equals("POST")){JsonNode b=body(x);String handle=requiredText(b,"cashierUsername",80);if(!handle.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,79}"))throw new BadRequest("Cashier username must use letters, numbers, dots, underscores, or hyphens");send(x,201,repository.createCashier(bid,handle,requiredText(b,"fullName",120),strongPassword(b),user.id()));return;}
        }
        if(p.length==5&&p[3].equals("cashiers")&&p[4].matches("[0-9]+")){int uid=id(p[4]);if(method.equals("PATCH")){boolean active=requiredBoolean(body(x),"active");if(!repository.setUserActive(bid,uid,active,user.id(),"CASHIER"))notFound(x,"Cashier");else send(x,200,Map.of("active",active));return;}}
        if(p.length==6&&p[3].equals("cashiers")&&p[5].equals("reset-password")&&method.equals("POST")){int uid=id(p[4]);if(!repository.resetUserPassword(bid,uid,strongPassword(body(x)),user.id(),"CASHIER"))notFound(x,"Cashier");else send(x,200,Map.of("message","Password reset"));return;}
        if((path.equals("/api/business/login-history")||path.equals("/api/business/logins"))&&method.equals("GET")){send(x,200,repository.loginHistory(bid,limit(x)));return;}
        if((path.equals("/api/business/activity")||path.equals("/api/business/audit"))&&method.equals("GET")){send(x,200,repository.activityLogs(bid,limit(x)));return;}
        send(x,404,Map.of("error","Business route not found"));
    }
    private void cashier(HttpExchange x,Principal user,String path,String method)throws IOException,SQLException{
        if(user.businessId()==null)throw new Forbidden("This account has no business workspace");
        int bid=user.businessId(),uid=user.id();
        if(path.equals("/api/cashier/overview")&&method.equals("GET")){send(x,200,repository.cashierOverview(bid,uid));return;}
        if((path.equals("/api/cashier/movements")||path.equals("/api/cashier/summary"))&&method.equals("GET")){
            if(path.endsWith("/summary"))send(x,200,repository.cashierSummary(bid,uid));
            else send(x,200,repository.findMovements(bid,limit(x),uid));
            return;
        }
        if(path.equals("/api/cashier/activity")&&method.equals("GET")){send(x,200,repository.cashierActivity(bid,uid,limit(x)));return;}
        send(x,404,Map.of("error","Cashier route not found"));
    }
    private void inventory(HttpExchange x,Principal user,String path,String method)throws IOException,SQLException{
        if(!user.role().equals("BUSINESS_ADMIN")&&!user.role().equals("CASHIER"))throw new Forbidden("This role cannot access business inventory");
        String role=user.role();int bid=user.businessId()==null?0:user.businessId();boolean admin=role.equals("BUSINESS_ADMIN");
        if(path.equals("/api/categories")){
            if(method.equals("GET")){send(x,200,repository.findCategories(bid));return;}
            if(method.equals("POST")){requireAdmin(admin);JsonNode b=body(x);send(x,201,repository.createCategory(bid,requiredText(b,"name",100),optionalText(b,"description",8000),user.id()));return;}
        }
        if(path.matches("/api/categories/[0-9]+")&&method.equals("PUT")){requireAdmin(admin);JsonNode b=body(x);var value=repository.updateCategory(bid,id(path.substring(path.lastIndexOf('/')+1)),requiredText(b,"name",100),optionalText(b,"description",8000),user.id());if(value==null)notFound(x,"Category");else send(x,200,value);return;}
        if(path.matches("/api/categories/[0-9]+")&&method.equals("DELETE")){requireAdmin(admin);if(!repository.deleteCategory(bid,id(path.substring(path.lastIndexOf('/')+1)),user.id()))notFound(x,"Category");else send(x,200,Map.of("message","Category deleted"));return;}
        if(path.equals("/api/suppliers")){
            if(method.equals("GET")){send(x,200,repository.findSuppliers(bid));return;}
            if(method.equals("POST")){requireAdmin(admin);JsonNode b=body(x);String email=optionalText(b,"contactEmail",120);if(email!=null&&!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))throw new BadRequest("Enter a valid supplier email");send(x,201,repository.createSupplier(bid,requiredText(b,"name",120),email,optionalText(b,"phone",40),user.id()));return;}
        }
        if(path.matches("/api/suppliers/[0-9]+")&&method.equals("PUT")){requireAdmin(admin);JsonNode b=body(x);String email=optionalText(b,"contactEmail",120);if(email!=null&&!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))throw new BadRequest("Enter a valid supplier email");var value=repository.updateSupplier(bid,id(path.substring(path.lastIndexOf('/')+1)),requiredText(b,"name",120),email,optionalText(b,"phone",40),user.id());if(value==null)notFound(x,"Supplier");else send(x,200,value);return;}
        if(path.matches("/api/suppliers/[0-9]+")&&method.equals("DELETE")){requireAdmin(admin);if(!repository.deleteSupplier(bid,id(path.substring(path.lastIndexOf('/')+1)),user.id()))notFound(x,"Supplier");else send(x,200,Map.of("message","Supplier deleted"));return;}
        if(path.equals("/api/items")){
            if(method.equals("GET")){send(x,200,repository.findItems(bid));return;}
            if(method.equals("POST")){requireAdmin(admin);JsonNode b=body(x);send(x,201,repository.createItem(bid,requiredText(b,"sku",50),requiredText(b,"name",120),optionalId(b,"categoryId"),optionalId(b,"supplierId"),integer(b,"quantity",0,0),integer(b,"reorderLevel",0,5),decimal(b,"price"),user.id()));return;}
        }
        if(path.equals("/api/stock")&&method.equals("GET")){send(x,200,repository.findItems(bid));return;}
        String[] p=path.split("/");if(p.length==4&&p[1].equals("api")&&p[2].equals("items")){
            requireAdmin(admin);int iid=id(p[3]);if(method.equals("PUT")){JsonNode b=body(x);var item=repository.updateItem(bid,iid,requiredText(b,"sku",50),requiredText(b,"name",120),optionalId(b,"categoryId"),optionalId(b,"supplierId"),integer(b,"reorderLevel",0,5),decimal(b,"price"),user.id());if(item==null)notFound(x,"Item");else send(x,200,item);return;}
            if(method.equals("DELETE")){if(!repository.deleteItem(bid,iid,user.id()))notFound(x,"Item");else send(x,200,Map.of("message","Item deleted"));return;}
        }
        if(path.equals("/api/movements")){
            if(method.equals("GET")){send(x,200,repository.findMovements(bid,limit(x),admin?null:user.id()));return;}
            if(method.equals("POST")){JsonNode b=body(x);int iid=positiveInteger(b,"itemId"),amount=integer(b,"quantityChange",1,-1);String type=requiredText(b,"movementType",10).toUpperCase(java.util.Locale.ROOT);if(!type.equals("IN")&&!type.equals("OUT"))throw new BadRequest("Movement type must be IN or OUT");String payment=optionalText(b,"paymentMethod",20);if(payment!=null){payment=payment.toUpperCase(java.util.Locale.ROOT);if(!java.util.Set.of("CASH","CARD","MOBILE_MONEY","BANK_TRANSFER","OTHER").contains(payment))throw new BadRequest("Choose a valid payment method");}var item=repository.recordMovement(bid,iid,type,amount,optionalText(b,"note",255),payment,optionalText(b,"paymentReference",80),optionalText(b,"personName",120),user.id());if(item==null)notFound(x,"Item");else send(x,201,Map.of("item",item,"message","Stock movement recorded"));return;}
        }
        throw new Forbidden("This role cannot access that route");
    }

    private static void requireRole(Principal p,String role){if(!role.equals(p.role()))throw new Forbidden("This role cannot access that page");}
    private static void requireAdmin(boolean ok){if(!ok)throw new Forbidden("Business administrator access required");}
    private JsonNode body(HttpExchange x)throws IOException{JsonNode b=mapper.readTree(x.getRequestBody());if(b==null||!b.isObject())throw new BadRequest("Request body must be a JSON object");return b;}
    private static String requiredText(JsonNode b,String field,int max){JsonNode v=b.get(field);if(v==null||v.isNull()||!v.isTextual())throw new BadRequest(field+" is required");String s=v.asText().trim();if(s.isEmpty()||s.length()>max)throw new BadRequest(field+" must be between 1 and "+max+" characters");return s;}
    private static String optionalText(JsonNode b,String field,int max){JsonNode v=b.get(field);if(v==null||v.isNull())return null;if(!v.isTextual())throw new BadRequest(field+" must be text");String s=v.asText().trim();if(s.length()>max)throw new BadRequest(field+" is too long");return s.isEmpty()?null:s;}
    private static String strongPassword(JsonNode b){String p=requiredText(b,"password",200);if(p.length()<12)throw new BadRequest("Use a password with at least 12 characters");return p;}
    private static int integer(JsonNode b,String field,int min,int fallback){JsonNode v=b.get(field);if(v==null)return fallback;if(!v.isIntegralNumber()||!v.canConvertToInt()||v.asInt()<min)throw new BadRequest(field+" must be an integer of "+min+" or greater");return v.asInt();}
    private static int positiveInteger(JsonNode b,String field){int n=integer(b,field,1,-1);if(n<1)throw new BadRequest(field+" must be a positive integer");return n;}
    private static Integer optionalId(JsonNode b,String f){JsonNode v=b.get(f);if(v==null||v.isNull())return null;if(!v.isIntegralNumber()||!v.canConvertToInt()||v.asInt()<1)throw new BadRequest(f+" must be a positive integer or null");return v.asInt();}
    private static BigDecimal decimal(JsonNode b,String f){JsonNode v=b.get(f);if(v==null)return BigDecimal.ZERO;try{BigDecimal n=v.isNumber()?v.decimalValue():v.isTextual()?new BigDecimal(v.asText()):null;if(n==null||n.signum()<0||n.precision()>10||n.scale()>2)throw new BadRequest(f+" must be a non-negative amount with up to 2 decimals");return n;}catch(NumberFormatException e){throw new BadRequest(f+" must be a valid amount");}}
    private static boolean requiredBoolean(JsonNode b,String f){JsonNode v=b.get(f);if(v==null||!v.isBoolean())throw new BadRequest(f+" must be true or false");return v.asBoolean();}
    private static int id(String value){try{int i=Integer.parseInt(value);if(i<1)throw new NumberFormatException();return i;}catch(NumberFormatException e){throw new BadRequest("ID must be a positive integer");}}
    private static int limit(HttpExchange x){String query=x.getRequestURI().getRawQuery();if(query==null)return 50;for(String p:query.split("&")){if(p.startsWith("limit=")){try{int n=Integer.parseInt(p.substring(6));if(n>0&&n<=200)return n;}catch(NumberFormatException ignored){}throw new BadRequest("Limit must be between 1 and 200");}}return 50;}
    private void notFound(HttpExchange x,String what)throws IOException{send(x,404,Map.of("error",what+" not found"));}
    private void send(HttpExchange x,int status,Object value)throws IOException{byte[] bytes=mapper.writeValueAsBytes(value);x.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");x.getResponseHeaders().set("Cache-Control","no-store");x.getResponseHeaders().set("X-Content-Type-Options","nosniff");x.sendResponseHeaders(status,bytes.length);x.getResponseBody().write(bytes);}
    private static class BadRequest extends RuntimeException{BadRequest(String m){super(m);}}
    private static class Forbidden extends RuntimeException{Forbidden(String m){super(m);}}
}
