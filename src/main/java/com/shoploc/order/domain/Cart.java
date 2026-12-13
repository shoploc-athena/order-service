package com.shoploc.order.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import com.shoploc.order.domain.exception.CartItemNotFoundException;
import com.shoploc.order.domain.exception.CartStoreConflictException;

/**
 * The single cart of a customer. The cart is immutable: each change returns a new cart.
 * <p>
 * MVP rule: articles can only be added from one store at a time ({@link #add}). Order creation still
 * accepts a cart of several stores (one order per store), so this rule can be lifted later.
 *
 * @param version incremented by the storage at each change; a change based on an older version is refused,
 *                so two concurrent changes (or a change during the order creation) never overwrite each other
 */
public record Cart(UUID customerId, List<CartItem> items, long version) {

    public Cart {
        Objects.requireNonNull(customerId, "customer id is required");
        items = List.copyOf(items);
    }

    /** The cart of a customer who never added anything (it is not stored yet). */
    public static Cart empty(UUID customerId) {
        return new Cart(customerId, List.of(), 0);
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

    /**
     * Adds an article. If it is already in the cart, the quantities are summed.
     *
     * @throws CartStoreConflictException if the cart already contains articles of another store
     */
    public Cart add(CartItem newItem) {
        storeIds().stream()
                .filter(storeId -> !storeId.equals(newItem.storeId()))
                .findFirst()
                .ifPresent(otherStoreId -> {
                    throw new CartStoreConflictException(otherStoreId);
                });

        List<CartItem> newItems = new ArrayList<>();
        boolean merged = false;
        for (CartItem item : items) {
            if (item.articleId().equals(newItem.articleId())) {
                newItems.add(item.withQuantity(item.quantity() + newItem.quantity()));
                merged = true;
            } else {
                newItems.add(item);
            }
        }
        if (!merged) {
            newItems.add(newItem);
        }
        return new Cart(customerId, newItems, version);
    }

    /** @throws CartItemNotFoundException if the article is not in the cart */
    public Cart changeQuantity(UUID articleId, int quantity) {
        if (items.stream().noneMatch(item -> item.articleId().equals(articleId))) {
            throw new CartItemNotFoundException(articleId);
        }
        List<CartItem> newItems = items.stream()
                .map(item -> item.articleId().equals(articleId) ? item.withQuantity(quantity) : item)
                .toList();
        return new Cart(customerId, newItems, version);
    }

    /** Removes the article. Removing an article that is not in the cart changes nothing (idempotent). */
    public Cart remove(UUID articleId) {
        return new Cart(customerId, items.stream().filter(item -> !item.articleId().equals(articleId)).toList(),
                version);
    }
}
