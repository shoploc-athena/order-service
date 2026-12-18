package com.shoploc.order.entity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One article of a cart (table cart_item), with the store that sells it. */
@Entity
@Table(name = "cart_item")
public class CartItem {

    /** Highest quantity of one article in the cart (protects the stock of the stores from abusive carts). */
    public static final int MAX_QUANTITY = 99;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "cart_id", nullable = false)
    private UUID cartId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "article_id", nullable = false)
    private UUID articleId;

    @Column(nullable = false)
    private int quantity;

    protected CartItem() {
        // required by JPA
    }

    /** A new article of the cart; the cart id is set when the cart is saved. */
    public CartItem(UUID storeId, UUID articleId, int quantity) {
        this.storeId = storeId;
        this.articleId = articleId;
        this.quantity = quantity;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCartId() {
        return cartId;
    }

    public void setCartId(UUID cartId) {
        this.cartId = cartId;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public UUID getArticleId() {
        return articleId;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }
}
