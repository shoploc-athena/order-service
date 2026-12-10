package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Row of cart (one per customer). Only read here; the cart rows are written by the cart feature. */
@Entity
@Table(name = "cart")
class CartEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, unique = true)
    private UUID customerId;

    protected CartEntity() {
        // required by JPA
    }
}
