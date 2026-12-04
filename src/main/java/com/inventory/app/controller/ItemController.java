package com.inventory.app.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.inventory.app.model.Item;
import com.inventory.app.repository.ItemRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

public class ItemController implements HttpHandler {
    private final ItemRepository repository;
    private final ObjectMapper mapper;
    public ItemController(ItemRepository repository, ObjectMapper mapper) { this.repository = repository; this.mapper = mapper; }

    @Override public void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if ("GET".equals(method) && "/api/items".equals(path)) {
                send(exchange, 200, repository.findAll()); return;
            }
            if ("POST".equals(method) && "/api/items".equals(path)) {
                JsonNode body = mapper.readTree(exchange.getRequestBody());
                if (body == null || !body.isObject()) { sendError(exchange, 400, "Request body must be a JSON object"); return; }
                String name = body.path("name").asText("").trim();
                if (name.isEmpty() || name.length() > 100) { sendError(exchange, 400, "Name must be between 1 and 100 characters"); return; }
                if (!isNonNegativeInteger(body.get("quantity"))) { sendError(exchange, 400, "Quantity must be a non-negative integer"); return; }
                BigDecimal price;
                try { price = new BigDecimal(body.path("price").asText("0")); }
                catch (NumberFormatException e) { sendError(exchange, 400, "Price must be a valid non-negative number"); return; }
                if (price.signum() < 0 || price.precision() > 10 || price.scale() > 2) { sendError(exchange, 400, "Price must be between 0 and 99999999.99 with up to 2 decimals"); return; }
                Item created = repository.create(new Item(0, name, body.get("quantity").asInt(), price, null));
                send(exchange, 201, created); return;
            }
            String[] parts = path.split("/");
            if (parts.length == 5 && "api".equals(parts[1]) && "items".equals(parts[2]) && "quantity".equals(parts[4])) {
                if (!"PATCH".equals(method)) { sendError(exchange, 400, "Use PATCH to update quantity"); return; }
                int id = parseId(parts[3]);
                JsonNode body = mapper.readTree(exchange.getRequestBody());
                if (body == null || !body.isObject() || !isNonNegativeInteger(body.get("quantity"))) { sendError(exchange, 400, "Quantity must be a non-negative integer"); return; }
                Item updated = repository.updateQuantity(id, body.get("quantity").asInt());
                if (updated == null) sendError(exchange, 404, "Item not found"); else send(exchange, 200, updated);
                return;
            }
            if (parts.length == 4 && "api".equals(parts[1]) && "items".equals(parts[2])) {
                if (!"DELETE".equals(method)) { sendError(exchange, 400, "Unsupported method for item"); return; }
                int id = parseId(parts[3]);
                if (!repository.deleteById(id)) sendError(exchange, 404, "Item not found"); else send(exchange, 200, new Message("Item deleted"));
                return;
            }
            sendError(exchange, 404, "Route not found");
        } catch (BadRequest e) {
            sendError(exchange, 400, e.getMessage());
        } catch (JsonProcessingException e) {
            sendError(exchange, 400, "Request body must contain valid JSON");
        } catch (Exception e) {
            e.printStackTrace(System.err);
            sendError(exchange, 500, "Server error while processing the request");
        } finally { exchange.close(); }
    }

    private int parseId(String value) {
        try { int id = Integer.parseInt(value); if (id <= 0) throw new NumberFormatException(); return id; }
        catch (NumberFormatException e) { throw new BadRequest("Item ID must be a positive integer"); }
    }
    private boolean isNonNegativeInteger(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= 0;
    }
    private void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes);
    }
    private void sendError(HttpExchange exchange, int status, String message) throws IOException { send(exchange, status, new ErrorResponse(message)); }
    private record ErrorResponse(String error) {}
    private record Message(String message) {}
    private static class BadRequest extends RuntimeException { BadRequest(String message) { super(message); } }
}
