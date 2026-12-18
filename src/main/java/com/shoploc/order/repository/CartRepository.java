package com.shoploc.order.repository;

import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.entity.Cart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Carts (one per customer). The parameters are bound by JPA: no SQL injection. */
public interface CartRepository extends JpaRepository<Cart, UUID> {

    Optional<Cart> findByCustomerId(UUID customerId);

    /**
     * Creates the cart with version 0 if the customer has none. ON CONFLICT DO NOTHING: when two first adds
     * run at the same time, only one cart is created, and the version check then refuses the second add.
     */
    @Modifying
    @Query(value = "INSERT INTO cart (id, customer_id) VALUES (:id, :customerId) ON CONFLICT (customer_id) DO NOTHING",
            nativeQuery = true)
    void createIfMissing(@Param("id") UUID id, @Param("customerId") UUID customerId);

    /**
     * Optimistic locking in one statement: increments the version only if it is still the one that was read.
     * It also locks the cart row until the end of the transaction, so two changes never run at the same time.
     *
     * @return 1 if the cart was updated, 0 if another request changed it since it was read
     */
    @Modifying
    @Query("update Cart c set c.version = c.version + 1 where c.customerId = :customerId and c.version = :version")
    int incrementVersion(@Param("customerId") UUID customerId, @Param("version") long version);
}
