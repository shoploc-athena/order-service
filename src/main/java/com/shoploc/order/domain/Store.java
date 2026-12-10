package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;

/** An active store, as read from the store-service. Its name is copied on the order. */
public record Store(UUID id, String name) {

    public Store {
        Objects.requireNonNull(id, "store id is required");
        Objects.requireNonNull(name, "store name is required");
    }
}
