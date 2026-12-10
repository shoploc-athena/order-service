package com.shoploc.order.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import com.shoploc.order.domain.Customer;
import com.shoploc.order.domain.PaymentMode;

/**
 * What the customer asks for: one pickup slot per store of the cart and a payment mode.
 * The customer comes from the token; the articles, prices and totals are never taken from the request.
 */
public record CreateOrderCommand(Customer customer, List<RequestedSlot> slots, PaymentMode paymentMode) {

    public CreateOrderCommand {
        Objects.requireNonNull(customer, "customer is required");
        Objects.requireNonNull(paymentMode, "payment mode is required");
        slots = List.copyOf(slots);
    }

    /** The pickup slot chosen for one store. */
    public record RequestedSlot(UUID storeId, Instant start, Instant end) {
    }
}
