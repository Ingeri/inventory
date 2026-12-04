package com.inventory.app.security;

import com.sun.net.httpserver.HttpExchange;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SessionManager {
    public static final String COOKIE = "inventory_session";
    private static final long LIFETIME_SECONDS = 8 * 60 * 60;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();

    public String create(Principal principal) {
        byte[] token = new byte[32]; random.nextBytes(token);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        sessions.put(value, new Entry(principal, Instant.now().plusSeconds(LIFETIME_SECONDS)));
        return value;
    }
    public Principal get(HttpExchange exchange) {
        String token = cookieValue(exchange.getRequestHeaders().getFirst("Cookie"));
        if (token == null) return null;
        Entry entry = sessions.get(token);
        if (entry == null) return null;
        if (entry.expiresAt().isBefore(Instant.now())) { sessions.remove(token); return null; }
        return entry.principal();
    }
    public void remove(HttpExchange exchange) {
        String token = cookieValue(exchange.getRequestHeaders().getFirst("Cookie"));
        if (token != null) sessions.remove(token);
    }
    public void setCookie(HttpExchange exchange, String token) {
        String secure = "https".equalsIgnoreCase(exchange.getRequestHeaders().getFirst("X-Forwarded-Proto")) ? "; Secure" : "";
        exchange.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + LIFETIME_SECONDS + secure);
    }
    public void clearCookie(HttpExchange exchange) {
        String secure = "https".equalsIgnoreCase(exchange.getRequestHeaders().getFirst("X-Forwarded-Proto")) ? "; Secure" : "";
        exchange.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0" + secure);
    }
    private static String cookieValue(String header) {
        if (header == null) return null;
        for (String part : header.split(";")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2 && COOKIE.equals(pair[0])) return pair[1];
        }
        return null;
    }
    private record Entry(Principal principal, Instant expiresAt) {}
}
