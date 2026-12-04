package com.inventory.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.app.config.DbConfig;
import com.inventory.app.controller.ApiController;
import com.inventory.app.repository.InventoryRepository;
import com.inventory.app.security.SessionManager;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.Executors;

public class Main {
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry(".html", "text/html; charset=utf-8"), Map.entry(".css", "text/css; charset=utf-8"),
            Map.entry(".js", "application/javascript; charset=utf-8"), Map.entry(".svg", "image/svg+xml"),
            Map.entry(".png", "image/png"), Map.entry(".ico", "image/x-icon"),
            Map.entry(".webmanifest", "application/manifest+json"), Map.entry(".json", "application/manifest+json"));
    public static void main(String[] args) throws Exception {
        DbConfig db = new DbConfig();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        InventoryRepository repository = new InventoryRepository(db);
        if(args.length>0 && "--reset-site-admin".equals(args[0])){repository.resetSiteAdminCredentials();return;}
        repository.ensureSiteAdmin();
        int port = Integer.parseInt(envOrDefault("PORT", "8080"));
        SessionManager sessions = new SessionManager(System.getenv("SESSION_SECRET"));
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/api/", new ApiController(repository, mapper, sessions));
        server.createContext("/", Main::serveStatic);
        server.setExecutor(Executors.newFixedThreadPool(Math.max(4, Runtime.getRuntime().availableProcessors())));
        server.start();
        System.out.println("Inventory app listening on 0.0.0.0:" + port);
    }
    private static void serveStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod()) && !"HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1); exchange.close(); return;
        }
        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath.equals("/") || requestPath.equals("/inventory") || requestPath.equals("/inventory/")) {
            requestPath = "/index.html";
        } else if (requestPath.matches("/inventory/about/?")) {
            requestPath = "/about.html";
        } else if (requestPath.matches("/inventory/contact/?")) {
            requestPath = "/contact.html";
        } else if (requestPath.matches("/inventory/(admin|business|cashier)/?")) {
            requestPath = "/index.html";
        } else if (requestPath.startsWith("/inventory/")) {
            requestPath = requestPath.substring("/inventory".length());
        }
        if (requestPath.contains("..") || requestPath.indexOf('\\') >= 0) { sendText(exchange, 400, "Bad request"); return; }
        String fileName = requestPath.substring(1);
        String type = TYPES.entrySet().stream().filter(e -> fileName.endsWith(e.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
        if (type == null) { sendText(exchange, 404, "Not found"); return; }
        try (var in = Main.class.getResourceAsStream("/public/" + fileName)) {
            if (in == null) { sendText(exchange, 404, "Not found"); return; }
            byte[] body = in.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.sendResponseHeaders(200, "HEAD".equals(exchange.getRequestMethod()) ? -1 : body.length);
            if (!"HEAD".equals(exchange.getRequestMethod())) exchange.getResponseBody().write(body);
            exchange.close();
        }
    }
    private static void sendText(HttpExchange exchange, int status, String message) throws IOException {
        byte[] bytes = message.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
    }
    private static String envOrDefault(String key, String fallback) { String value = System.getenv(key); return value == null || value.isBlank() ? fallback : value; }
}
