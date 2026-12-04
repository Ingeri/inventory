package com.inventory.app.security;

public record Principal(int id, Integer businessId, String role, String username,
                        String loginIdentifier, String fullName, String businessName,
                        String businessSlug) {}
