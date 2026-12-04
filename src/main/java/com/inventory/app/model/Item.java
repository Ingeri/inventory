package com.inventory.app.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record Item(int id, String sku, String name, Integer categoryId, String categoryName,
                   Integer supplierId, String supplierName, int quantity, int reorderLevel,
                   BigDecimal price, LocalDateTime updatedAt) {}
