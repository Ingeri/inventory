package com.inventory.app.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.app.repository.InventoryRepository;
import com.inventory.app.repository.InventoryRepository.InsufficientStockException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Map;

public class ApiController implements HttpHandler {
    private final InventoryRepository repository;
    private final ObjectMapper mapper;
    public ApiController(InventoryRepository repository, ObjectMapper mapper) { this.repository = repository; this.mapper = mapper; }

    @Override public void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/api/categories")) {
                if ("GET".equals(method)) { send(exchange, 200, repository.findCategories()); return; }
                if ("POST".equals(method)) {
                    JsonNode body = body(exchange);
                    String name = requiredText(body, "name", 100);
                    String description = optionalText(body, "description", Integer.MAX_VALUE);
                    send(exchange, 201, repository.createCategory(name, description)); return;
                }
            }
            if (path.equals("/api/suppliers")) {
                if ("GET".equals(method)) { send(exchange, 200, repository.findSuppliers()); return; }
                if ("POST".equals(method)) {
                    JsonNode body = body(exchange);
                    String name = requiredText(body, "name", 120);
                    String email = optionalText(body, "contactEmail", 120);
                    String phone = optionalText(body, "phone", 40);
                    if (email != null && !email.isBlank() && !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new BadRequest("Enter a valid supplier email address");
                    send(exchange, 201, repository.createSupplier(name, email, phone)); return;
                }
            }
            if (path.equals("/api/items")) {
                if ("GET".equals(method)) { send(exchange, 200, repository.findItems()); return; }
                if ("POST".equals(method)) {
                    JsonNode body = body(exchange);
                    String sku = requiredText(body, "sku", 50);
                    String name = requiredText(body, "name", 120);
                    int quantity = integer(body, "quantity", 0, 0);
                    int reorderLevel = integer(body, "reorderLevel", 0, 5);
                    BigDecimal price = decimal(body, "price", BigDecimal.ZERO);
                    send(exchange, 201, repository.createItem(sku, name, optionalId(body, "categoryId"), optionalId(body, "supplierId"), quantity, reorderLevel, price)); return;
                }
            }
            String[] parts = path.split("/");
            if (parts.length == 4 && "api".equals(parts[1]) && "items".equals(parts[2])) {
                int id = positiveId(parts[3]);
                if ("PUT".equals(method)) {
                    JsonNode body = body(exchange);
                    String sku = requiredText(body, "sku", 50);
                    String name = requiredText(body, "name", 120);
                    int reorderLevel = integer(body, "reorderLevel", 0, 5);
                    BigDecimal price = decimal(body, "price", BigDecimal.ZERO);
                    var item = repository.updateItem(id, sku, name, optionalId(body, "categoryId"), optionalId(body, "supplierId"), reorderLevel, price);
                    if (item == null) notFound(exchange, "Item"); else send(exchange, 200, item);
                    return;
                }
                if ("DELETE".equals(method)) {
                    if (!repository.deleteItem(id)) notFound(exchange, "Item"); else send(exchange, 200, Map.of("message", "Item deleted"));
                    return;
                }
            }
            if (path.equals("/api/movements")) {
                if ("GET".equals(method)) {
                    int limit = 50;
                    String raw = queryParam(exchange.getRequestURI().getRawQuery(), "limit");
                    if (raw != null) {
                        try { limit = Integer.parseInt(raw); } catch (NumberFormatException e) { throw new BadRequest("Limit must be a number between 1 and 200"); }
                        if (limit < 1 || limit > 200) throw new BadRequest("Limit must be between 1 and 200");
                    }
                    send(exchange, 200, repository.findMovements(limit)); return;
                }
                if ("POST".equals(method)) {
                    JsonNode body = body(exchange);
                    int itemId = positiveId(requiredInteger(body, "itemId"));
                    int amount = integer(body, "quantityChange", -1, -1);
                    if (amount <= 0) throw new BadRequest("Quantity change must be a positive integer");
                    String type = requiredText(body, "movementType", 10).toUpperCase(java.util.Locale.ROOT);
                    if (!type.equals("IN") && !type.equals("OUT")) throw new BadRequest("Movement type must be IN or OUT");
                    String note = optionalText(body, "note", 255);
                    var item = repository.recordMovement(itemId, type, amount, note);
                    if (item == null) notFound(exchange, "Item");
                    else send(exchange, 201, Map.of("item", item, "message", "Stock movement recorded"));
                    return;
                }
            }
            send(exchange, 404, Map.of("error", "Route not found"));
        } catch (BadRequest e) {
            send(exchange, 400, Map.of("error", e.getMessage()));
        } catch (InsufficientStockException e) {
            send(exchange, 400, Map.of("error", e.getMessage(), "available", e.getAvailable()));
        } catch (JsonProcessingException e) {
            send(exchange, 400, Map.of("error", "Request body must contain valid JSON"));
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) send(exchange, 400, Map.of("error", "That SKU or category name is already in use"));
            else if ("23503".equals(e.getSQLState())) send(exchange, 400, Map.of("error", "Choose an existing category, supplier, and item"));
            else if ("23514".equals(e.getSQLState())) send(exchange, 400, Map.of("error", "The submitted values do not meet the inventory rules"));
            else { e.printStackTrace(System.err); send(exchange, 500, Map.of("error", "Database error while processing the request")); }
        } catch (Exception e) {
            e.printStackTrace(System.err);
            send(exchange, 500, Map.of("error", "Server error while processing the request"));
        } finally { exchange.close(); }
    }
    private JsonNode body(HttpExchange exchange) throws IOException {
        JsonNode value = mapper.readTree(exchange.getRequestBody());
        if (value == null || !value.isObject()) throw new BadRequest("Request body must be a JSON object");
        return value;
    }
    private static String requiredText(JsonNode body, String field, int max) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull() || !value.isTextual()) throw new BadRequest(field + " is required");
        String text = value.asText().trim();
        if (text.isEmpty() || text.length() > max) throw new BadRequest(field + " must be between 1 and " + max + " characters");
        return text;
    }
    private static String optionalText(JsonNode body, String field, int max) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw new BadRequest(field + " must be text");
        String text = value.asText().trim();
        if (text.length() > max) throw new BadRequest(field + " is too long");
        return text.isEmpty() ? null : text;
    }
    private static int integer(JsonNode body, String field, int minimum, int fallback) {
        JsonNode value = body.get(field);
        if (value == null) return fallback;
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < minimum) throw new BadRequest(field + " must be an integer of " + minimum + " or greater");
        return value.asInt();
    }
    private static int requiredInteger(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) throw new BadRequest(field + " must be an integer");
        return value.asInt();
    }
    private static Integer optionalId(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() <= 0) throw new BadRequest(field + " must be a positive integer or null");
        return value.asInt();
    }
    private static BigDecimal decimal(JsonNode body, String field, BigDecimal fallback) {
        JsonNode value = body.get(field);
        if (value == null) return fallback;
        try {
            BigDecimal result = value.isNumber() ? value.decimalValue() : value.isTextual() ? new BigDecimal(value.asText()) : null;
            if (result == null || result.signum() < 0 || result.precision() > 10 || result.scale() > 2) throw new BadRequest(field + " must be between 0 and 99999999.99 with up to 2 decimals");
            return result;
        } catch (NumberFormatException e) { throw new BadRequest(field + " must be a valid non-negative number"); }
    }
    private static int positiveId(String raw) {
        try { return positiveId(Integer.parseInt(raw)); }
        catch (NumberFormatException e) { throw new BadRequest("ID must be a positive integer"); }
    }
    private static int positiveId(int id) { if (id <= 0) throw new BadRequest("ID must be a positive integer"); return id; }
    private static String queryParam(String query, String name) {
        if (query == null) return null;
        for (String part : query.split("&")) { String[] pair = part.split("=", 2); if (pair[0].equals(name)) return pair.length == 2 ? pair[1] : ""; }
        return null;
    }
    private void notFound(HttpExchange exchange, String type) throws IOException { send(exchange, 404, Map.of("error", type + " not found")); }
    private void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes);
    }
    private static class BadRequest extends RuntimeException { BadRequest(String message) { super(message); } }
}
