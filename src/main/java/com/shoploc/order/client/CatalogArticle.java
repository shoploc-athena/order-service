package com.shoploc.order.client;

import java.util.UUID;

/**
 * A published article, as read from store-service.
 *
 * @param priceCents   current price in cents: the order always uses this price, never one sent by the client
 * @param stockManaged true for a product (its stock must be reserved), false for a service (no stock)
 * @param inStock      false when a product has no stock left (a service is always in stock); the exact
 *                     quantity is not exposed by store-service, it is checked by the reservation
 */
public record CatalogArticle(UUID id, String name, long priceCents, boolean stockManaged, boolean inStock) {
}
