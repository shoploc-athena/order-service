package com.shoploc.order.domain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** The single cart of a customer. It may contain articles from several stores. */
public record Cart(UUID customerId, List<CartItem> items) {

    public Cart {
        Objects.requireNonNull(customerId, "customer id is required");
        items = List.copyOf(items);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** The stores of the cart, in the order their articles were read. One order is created per store. */
    public Set<UUID> storeIds() {
        Set<UUID> storeIds = new LinkedHashSet<>();
        items.forEach(item -> storeIds.add(item.storeId()));
        return storeIds;
    }

    public List<CartItem> itemsOf(UUID storeId) {
        return items.stream().filter(item -> item.storeId().equals(storeId)).toList();
    }
}
