package com.inventory.app.model;

import java.time.LocalDateTime;

public record Supplier(int id, String name, String contactEmail, String phone, LocalDateTime createdAt) {}
