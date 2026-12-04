package com.inventory.app.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

public final class DbConfig {
    private final String url;
    private final String user;
    private final String password;

    public DbConfig() {
        String databaseUrl = System.getenv("DATABASE_URL");
        if (databaseUrl != null && !databaseUrl.isBlank()) {
            Parsed parsed = parseDatabaseUrl(databaseUrl);
            this.url = parsed.url();
            this.user = parsed.user();
            this.password = parsed.password();
        } else {
            String dbUrl = envOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/inventory");
            if (dbUrl.startsWith("postgres://") || dbUrl.startsWith("postgresql://")) {
                Parsed parsed = parseDatabaseUrl(dbUrl);
                this.url = parsed.url();
                this.user = parsed.user();
                this.password = parsed.password();
            } else {
                this.url = dbUrl;
                this.user = envOrDefault("DB_USER", "campus_ride_user");
                this.password = envOrDefault("DB_PASSWORD", "change_this_password");
            }
        }
    }

    private static Parsed parseDatabaseUrl(String value) {
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("postgres") || scheme.equalsIgnoreCase("postgresql"))) {
                throw new IllegalArgumentException("DATABASE_URL must use postgres:// or postgresql://");
            }
            String[] credentials = uri.getRawUserInfo() == null ? new String[]{"", ""} : uri.getRawUserInfo().split(":", 2);
            String user = decode(credentials[0]);
            String password = credentials.length > 1 ? decode(credentials[1]) : "";
            String host = uri.getHost();
            if (host == null || uri.getPath() == null || uri.getPath().length() < 2) {
                throw new IllegalArgumentException("DATABASE_URL must include a host and database name");
            }
            int port = uri.getPort() == -1 ? 5432 : uri.getPort();
            String jdbc = "jdbc:postgresql://" + host + ":" + port + uri.getRawPath();
            if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) jdbc += "?" + uri.getRawQuery();
            return new Parsed(jdbc, user, password);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid DATABASE_URL: " + e.getMessage(), e);
        }
    }

    private static String decode(String value) {
        // URLDecoder treats '+' as a space, but '+' is valid in URI user-info.
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
    public String url() { return url; }
    public String user() { return user; }
    public String password() { return password; }
    private record Parsed(String url, String user, String password) {}
}
