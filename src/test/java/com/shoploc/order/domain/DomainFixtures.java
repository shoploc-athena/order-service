package com.shoploc.order.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Small builders shared by the domain tests. Fake data only. */
public final class DomainFixtures {

    public static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    public static final Customer CUSTOMER = new Customer(UUID.randomUUID(), "Client");

    private DomainFixtures() {
    }

    public static Store store(String name) {
        return new Store(UUID.randomUUID(), name);
    }

    public static PickupSlot slot() {
        return new PickupSlot(NOW.plusSeconds(3600), NOW.plusSeconds(5400));
    }

    public static OrderLine line(long unitPriceCents, int quantity) {
        return new OrderLine(UUID.randomUUID(), "Bread", unitPriceCents, quantity, true);
    }

    public static Order order(UUID checkoutId, Store store, OrderLine... lines) {
        return Order.create(checkoutId, CUSTOMER, store, slot(), List.of(lines), PaymentMode.ON_SITE, NOW);
    }
}
