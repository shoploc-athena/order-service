package com.shoploc.order.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.shoploc.order.entity.CartItem;

/**
 * The cart of a customer as it was read, with its version. A change is saved only if the cart still has this
 * version (see {@link CartPersistenceService}), so an article added meanwhile is never lost.
 *
 * @param version 0 for a customer who never added anything (the cart row does not exist yet)
 */
public record CartContent(UUID customerId, long version, List<CartItem> items) {

    public CartContent {
        items = List.copyOf(items);
    }

    static CartContent empty(UUID customerId) {
        return new CartContent(customerId, 0, List.of());
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** The stores of the cart, in the order their articles were read. One order is created per store. */
    public Set<UUID> storeIds() {
        Set<UUID> storeIds = new LinkedHashSet<>();
        items.forEach(item -> storeIds.add(item.getStoreId()));
        return storeIds;
    }

    public List<CartItem> itemsOf(UUID storeId) {
        return items.stream().filter(item -> item.getStoreId().equals(storeId)).toList();
    }
}
