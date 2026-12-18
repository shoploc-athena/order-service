package com.shoploc.order.entity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The single cart of a customer (table cart). Its articles are {@link CartItem} rows.
 * <p>
 * The version is not a JPA {@code @Version}: it is checked and incremented by
 * {@code CartRepository.incrementVersion} in the same SQL statement, before every change of the articles.
 * A change based on an older version is refused, so two concurrent changes (or a change during the order
 * creation) never overwrite each other.
 */
@Entity
@Table(name = "cart")
public class Cart {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, unique = true)
    private UUID customerId;

    @Column(nullable = false)
    private long version;

    protected Cart() {
        // required by JPA
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public long getVersion() {
        return version;
    }
}
