package com.shoploc.order.repository;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Articles of the carts. */
public interface CartItemRepository extends JpaRepository<CartItem, UUID> {

    List<CartItem> findByCartIdOrderByStoreIdAscArticleIdAsc(UUID cartId);

    @Modifying
    @Query("delete from CartItem i where i.cartId = :cartId")
    void deleteByCartId(@Param("cartId") UUID cartId);
}
