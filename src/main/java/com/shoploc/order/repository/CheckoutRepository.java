package com.shoploc.order.repository;

import java.util.UUID;
import com.shoploc.order.entity.Checkout;
import org.springframework.data.jpa.repository.JpaRepository;

/** Checkouts; saving one also saves its orders, their lines and their history (cascade). */
public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {
}
