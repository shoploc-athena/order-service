package com.shoploc.order.client;

import java.util.UUID;

/** An active store, as read from store-service. Its name is copied on the order. */
public record CatalogStore(UUID id, String name) {
}
