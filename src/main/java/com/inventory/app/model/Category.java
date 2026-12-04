package com.inventory.app.model;

import java.time.LocalDateTime;

public record Category(int id, String name, String description, LocalDateTime createdAt) {}
