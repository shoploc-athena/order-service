package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Row of cart (one per customer). It is created and its version incremented with queries in
 * {@link JpaCartAdapter}, so the version check and the update are one atomic statement.
 */
@Entity
@Table(name = "cart")
class CartEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, unique = true)
    private UUID customerId;

    @Column(nullable = false)
    private long version;

    protected CartEntity() {
        // required by JPA
    }

    UUID id() {
        return id;
    }

    long version() {
        return version;
    }
}
