package com.shoploc.order.domain;

/** How the customer pays. Same values as the chk_payment_mode constraint of the database. */
public enum PaymentMode {
    ON_SITE,
    ONLINE,
    WALLET
}
