package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * The customer who places the order. The id always comes from the token (sub claim),
 * never from the request body.
 */
public record Customer(UUID id, String displayName) {

    public Customer {
        Objects.requireNonNull(id, "customer id is required");
        Objects.requireNonNull(displayName, "customer display name is required");
    }
}
