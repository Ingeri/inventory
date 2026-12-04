package com.inventory.app.security;

import com.sun.net.httpserver.HttpExchange;
import java.security.SecureRandom;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SessionManager {
    public static final String COOKIE = "inventory_session";
    private static final long LIFETIME_SECONDS = 8 * 60 * 60;
    private final SecureRandom random = new SecureRandom();
    private final byte[] signingKey;
    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();

    public SessionManager(String secret) {
        if (secret == null || secret.isBlank()) {
            signingKey = new byte[32];
            random.nextBytes(signingKey);
        } else signingKey = secret.getBytes(StandardCharsets.UTF_8);
    }
    public SessionManager() { this(null); }

    public String create(Principal principal) {
        byte[] token = new byte[32]; random.nextBytes(token);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        String value = nonce + "." + sign(nonce);
        sessions.put(value, new Entry(principal, Instant.now().plusSeconds(LIFETIME_SECONDS)));
        return value;
    }
    public Principal get(HttpExchange exchange) {
        String token = cookieValue(exchange.getRequestHeaders().getFirst("Cookie"));
        if (token == null) return null;
        int separator = token.indexOf('.');
        if (separator < 1 || !MessageDigest.isEqual(sign(token.substring(0, separator)).getBytes(StandardCharsets.US_ASCII), token.substring(separator + 1).getBytes(StandardCharsets.US_ASCII))) return null;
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
    private String sign(String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(nonce.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) { throw new IllegalStateException("Unable to sign session token", e); }
    }
    private record Entry(Principal principal, Instant expiresAt) {}
}
