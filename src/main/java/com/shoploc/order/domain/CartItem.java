package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;
import com.shoploc.order.domain.exception.InvalidQuantityException;

/** One article of the cart, with the store that sells it. */
public record CartItem(UUID storeId, UUID articleId, int quantity) {

    /** Highest quantity of one article in the cart (protects the stock of the stores from abusive carts). */
    public static final int MAX_QUANTITY = 99;

    public CartItem {
        Objects.requireNonNull(storeId, "store id is required");
        Objects.requireNonNull(articleId, "article id is required");
        if (quantity <= 0 || quantity > MAX_QUANTITY) {
            throw new InvalidQuantityException(quantity);
        }
    }

    public CartItem withQuantity(int newQuantity) {
        return new CartItem(storeId, articleId, newQuantity);
    }
}
