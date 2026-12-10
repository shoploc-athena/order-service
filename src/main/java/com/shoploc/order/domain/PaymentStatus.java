package com.shoploc.order.domain;

/** Payment state of an order. Same values as the chk_payment_status constraint of the database. */
public enum PaymentStatus {
    TO_PAY,
    IN_PROGRESS,
    PAID,
    FAILED,
    REFUND_DUE,
    REFUNDED
}
