package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * A published article, as read from the store-service.
 *
 * @param priceCents   current price in cents: the order always uses this price, never one sent by the client
 * @param stockManaged true for a product (its stock must be reserved), false for a service (no stock)
 */
public record Article(UUID id, String name, long priceCents, boolean stockManaged) {

    public Article {
        Objects.requireNonNull(id, "article id is required");
        Objects.requireNonNull(name, "article name is required");
        if (priceCents < 0) {
            throw new IllegalArgumentException("price must not be negative");
        }
    }
}
