package com.shoploc.order.application.port.in;

import java.util.Objects;
import java.util.UUID;

/**
 * What the customer asks for: an article of a store, with a quantity. The customer comes from the token;
 * the price and the availability are read from the store-service, never from the request.
 */
public record AddCartItemCommand(UUID customerId, UUID storeId, UUID articleId, int quantity) {

    public AddCartItemCommand {
        Objects.requireNonNull(customerId, "customer id is required");
        Objects.requireNonNull(storeId, "store id is required");
        Objects.requireNonNull(articleId, "article id is required");
    }
}
