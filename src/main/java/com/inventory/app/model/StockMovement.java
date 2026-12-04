package com.inventory.app.model;

import java.time.LocalDateTime;

public record StockMovement(int id, int itemId, String itemSku, String itemName,
                            String movementType, int quantityChange, String note,
                            String paymentMethod, String paymentReference, String personName,
                            LocalDateTime createdAt) {}
