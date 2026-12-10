package com.shoploc.order.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** One validation of the cart by the customer. It groups the orders created at the same time (one per store). */
public record Checkout(UUID id, UUID customerId, List<Order> orders, Instant createdAt) {

    public Checkout {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(customerId, "customer id is required");
        Objects.requireNonNull(createdAt, "creation date is required");
        orders = List.copyOf(orders);
        if (orders.isEmpty()) {
            throw new IllegalArgumentException("a checkout needs at least one order");
        }
        if (orders.stream().anyMatch(order -> !order.checkoutId().equals(id))) {
            throw new IllegalArgumentException("every order must belong to this checkout");
        }
    }

    public long totalCents() {
        return orders.stream().mapToLong(Order::totalCents).reduce(0L, Math::addExact);
    }

    /**
     * SHA-256 of what was ordered (stores, slots, articles, quantities). Stored in order_checkout.request_hash
     * so that the idempotency ticket (GLOP-108) can tell a replayed request from a different one.
     */
    public String fingerprint() {
        StringBuilder content = new StringBuilder(customerId.toString());
        for (Order order : orders) {
            content.append('|').append(order.store().id())
                    .append('|').append(order.pickupSlot().start())
                    .append('|').append(order.pickupSlot().end())
                    .append('|').append(order.paymentMode());
            for (OrderLine line : order.lines()) {
                content.append('|').append(line.articleId()).append('x').append(line.quantity());
            }
        }
        return sha256(content.toString());
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // Every Java runtime must provide SHA-256, so this cannot happen.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
