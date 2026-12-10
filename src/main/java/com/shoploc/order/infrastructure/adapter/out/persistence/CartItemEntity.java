package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.UUID;
import com.shoploc.order.domain.CartItem;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Row of cart_item. */
@Entity
@Table(name = "cart_item")
class CartItemEntity {

    @Id
    private UUID id;

    @Column(name = "cart_id", nullable = false)
    private UUID cartId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "article_id", nullable = false)
    private UUID articleId;

    @Column(nullable = false)
    private int quantity;

    protected CartItemEntity() {
        // required by JPA
    }

    CartItem toDomain() {
        return new CartItem(storeId, articleId, quantity);
    }
}
