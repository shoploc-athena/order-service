package com.shoploc.order.application.service;

import java.time.Duration;
import java.util.Objects;

/**
 * Business settings of order creation, read from the configuration by the infrastructure.
 *
 * @param minLeadTime          shortest delay between now and the start of a pickup slot
 * @param onlinePaymentEnabled when false, ONLINE payment is refused
 */
public record OrderSettings(Duration minLeadTime, boolean onlinePaymentEnabled) {

    public OrderSettings {
        Objects.requireNonNull(minLeadTime, "minimal lead time is required");
        if (minLeadTime.isNegative()) {
            throw new IllegalArgumentException("minimal lead time must not be negative");
        }
    }
}
