package com.shoploc.order.domain;

/**
 * Life cycle of an order. Same values as the chk_order_status constraint of the database.
 * Only CONFIRMED is used for now; the transitions come with the state machine (GLOP-90).
 */
public enum OrderStatus {
    CONFIRMED,
    PREPARING,
    READY,
    COLLECTED,
    CANCELLED,
    EXPIRED
}
