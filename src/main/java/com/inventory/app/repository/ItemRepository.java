package com.inventory.app.repository;

import com.inventory.app.config.DbConfig;
import com.inventory.app.model.Item;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ItemRepository {
    private final DbConfig config;
    public ItemRepository(DbConfig config) { this.config = config; }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(config.url(), config.user(), config.password());
    }

    public List<Item> findAll() throws SQLException {
        String sql = "SELECT id, name, quantity, price, updated_at FROM items ORDER BY id";
        List<Item> items = new ArrayList<>();
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) items.add(readItem(rs));
        }
        return items;
    }

    public Item create(Item item) throws SQLException {
        String sql = "INSERT INTO items (name, quantity, price) VALUES (?, ?, ?) RETURNING id, name, quantity, price, updated_at";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, item.getName()); ps.setInt(2, item.getQuantity()); ps.setBigDecimal(3, item.getPrice());
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return readItem(rs); }
        }
        throw new SQLException("Item insert did not return a row");
    }

    public Item updateQuantity(int id, int quantity) throws SQLException {
        String sql = "UPDATE items SET quantity = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? RETURNING id, name, quantity, price, updated_at";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, quantity); ps.setInt(2, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? readItem(rs) : null; }
        }
    }

    public boolean deleteById(int id) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("DELETE FROM items WHERE id = ?")) {
            ps.setInt(1, id); return ps.executeUpdate() > 0;
        }
    }

    private Item readItem(ResultSet rs) throws SQLException {
        Timestamp updated = rs.getTimestamp("updated_at");
        return new Item(rs.getInt("id"), rs.getString("name"), rs.getInt("quantity"), rs.getBigDecimal("price"), updated == null ? null : updated.toLocalDateTime());
    }
}
