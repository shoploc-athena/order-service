package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.domain.Cart;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Outbound adapter: reads and empties the cart with JPA queries (parameters are bound, no SQL injection). */
@Component
class JpaCartAdapter implements CartPort {

    private final EntityManager entityManager;

    JpaCartAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Cart> findByCustomerId(UUID customerId) {
        List<UUID> cartIds = entityManager.createQuery(
                        "select c.id from CartEntity c where c.customerId = :customerId", UUID.class)
                .setParameter("customerId", customerId)
                .getResultList();
        if (cartIds.isEmpty()) {
            return Optional.empty();
        }
        List<CartItemEntity> items = entityManager.createQuery(
                        "select i from CartItemEntity i where i.cartId = :cartId order by i.storeId, i.articleId",
                        CartItemEntity.class)
                .setParameter("cartId", cartIds.getFirst())
                .getResultList();
        return Optional.of(new Cart(customerId, items.stream().map(CartItemEntity::toDomain).toList()));
    }

    /** Keeps the cart row (one per customer) and removes its articles. Must run in the caller's transaction. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clear(UUID customerId) {
        entityManager.createQuery("""
                        delete from CartItemEntity i
                        where i.cartId in (select c.id from CartEntity c where c.customerId = :customerId)""")
                .setParameter("customerId", customerId)
                .executeUpdate();
    }
}
