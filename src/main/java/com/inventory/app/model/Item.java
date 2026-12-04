package com.inventory.app.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class Item {
    private int id;
    private String name;
    private int quantity;
    private BigDecimal price;
    private LocalDateTime updatedAt;

    public Item() {}
    public Item(int id, String name, int quantity, BigDecimal price, LocalDateTime updatedAt) {
        this.id = id; this.name = name; this.quantity = quantity; this.price = price; this.updatedAt = updatedAt;
    }
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
