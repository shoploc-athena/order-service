package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.exception.CartModifiedException;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbound adapter: reads and writes the cart with JPA queries (parameters are bound, no SQL injection).
 * <p>
 * Optimistic locking: each write first runs {@code version = version + 1 WHERE version = <read version>}.
 * If another request changed the cart in between, no row matches and the write is refused. The update
 * also locks the cart row until the end of the transaction, so two writes never run at the same time.
 */
@Component
class JpaCartAdapter implements CartPort {

    private final EntityManager entityManager;

    JpaCartAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Cart> findByCustomerId(UUID customerId) {
        return findCartRow(customerId).map(row -> {
            List<CartItemEntity> items = entityManager.createQuery(
                            "select i from CartItemEntity i where i.cartId = :cartId order by i.storeId, i.articleId",
                            CartItemEntity.class)
                    .setParameter("cartId", row.id())
                    .getResultList();
            return new Cart(customerId, items.stream().map(CartItemEntity::toDomain).toList(), row.version());
        });
    }

    @Override
    @Transactional
    public void save(Cart cart) {
        createCartRowIfMissing(cart.customerId());
        UUID cartId = incrementVersion(cart);
        deleteItems(cartId);
        cart.items().forEach(item -> entityManager.persist(new CartItemEntity(cartId, item)));
    }

    /** Keeps the cart row (one per customer) and removes its articles. Must run in the caller's transaction. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clear(Cart cart) {
        deleteItems(incrementVersion(cart));
    }

    private Optional<CartEntity> findCartRow(UUID customerId) {
        return entityManager.createQuery("select c from CartEntity c where c.customerId = :customerId", CartEntity.class)
                .setParameter("customerId", customerId)
                .getResultStream()
                .findFirst();
    }

    /**
     * Creates the row with version 0. ON CONFLICT DO NOTHING: if two first adds run at the same time,
     * only one row is created and the version check then refuses the second add.
     */
    private void createCartRowIfMissing(UUID customerId) {
        entityManager.createNativeQuery(
                        "INSERT INTO cart (id, customer_id) VALUES (:id, :customerId) ON CONFLICT (customer_id) DO NOTHING")
                .setParameter("id", UUID.randomUUID())
                .setParameter("customerId", customerId)
                .executeUpdate();
    }

    /** @return the id of the cart row; throws CartModifiedException if the cart changed since it was read */
    private UUID incrementVersion(Cart cart) {
        int updated = entityManager.createQuery("""
                        update CartEntity c set c.version = c.version + 1
                        where c.customerId = :customerId and c.version = :version""")
                .setParameter("customerId", cart.customerId())
                .setParameter("version", cart.version())
                .executeUpdate();
        if (updated == 0) {
            throw new CartModifiedException();
        }
        return entityManager.createQuery("select c.id from CartEntity c where c.customerId = :customerId", UUID.class)
                .setParameter("customerId", cart.customerId())
                .getSingleResult();
    }

    private void deleteItems(UUID cartId) {
        entityManager.createQuery("delete from CartItemEntity i where i.cartId = :cartId")
                .setParameter("cartId", cartId)
                .executeUpdate();
    }
}
