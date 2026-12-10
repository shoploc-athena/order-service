package com.shoploc.order.domain;

import static com.shoploc.order.domain.DomainFixtures.CUSTOMER;
import static com.shoploc.order.domain.DomainFixtures.NOW;
import static com.shoploc.order.domain.DomainFixtures.line;
import static com.shoploc.order.domain.DomainFixtures.order;
import static com.shoploc.order.domain.DomainFixtures.slot;
import static com.shoploc.order.domain.DomainFixtures.store;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderTest {

    private static final UUID CHECKOUT_ID = UUID.randomUUID();

    @Test
    void aNewOrderIsConfirmedAndToPay() {
        Store bakery = store("Bakery");

        Order order = order(CHECKOUT_ID, bakery, line(250, 2), line(100, 1));

        assertThat(order.id()).isNotNull();
        assertThat(order.checkoutId()).isEqualTo(CHECKOUT_ID);
        assertThat(order.customer()).isEqualTo(CUSTOMER);
        assertThat(order.store()).isEqualTo(bakery);
        assertThat(order.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.paymentStatus()).isEqualTo(PaymentStatus.TO_PAY);
        assertThat(order.paymentMode()).isEqualTo(PaymentMode.ON_SITE);
        assertThat(order.createdAt()).isEqualTo(NOW);
        assertThat(order.totalCents()).isEqualTo(600);
    }

    @Test
    void thePickupCodeHasSixDigits() {
        Order order = order(CHECKOUT_ID, store("Bakery"), line(100, 1));

        assertThat(order.pickupCode()).matches("\\d{6}");
    }

    @Test
    void everyOrderGetsItsOwnId() {
        Store bakery = store("Bakery");

        assertThat(order(CHECKOUT_ID, bakery, line(100, 1)).id())
                .isNotEqualTo(order(CHECKOUT_ID, bakery, line(100, 1)).id());
    }

    @Test
    void refusesAnOrderWithoutLines() {
        List<OrderLine> noLines = List.of();
        Store bakery = store("Bakery");
        PickupSlot slot = slot();

        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, CUSTOMER, bakery, slot, noLines, PaymentMode.ON_SITE, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLinesCannotBeChangedAfterCreation() {
        List<OrderLine> lines = new ArrayList<>(List.of(line(100, 1)));
        Order order = Order.create(CHECKOUT_ID, CUSTOMER, store("Bakery"), slot(), lines, PaymentMode.ON_SITE, NOW);

        lines.add(line(999, 1));

        assertThat(order.lines()).hasSize(1);
        assertThatThrownBy(() -> order.lines().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void refusesMissingRequiredValues() {
        Store bakery = store("Bakery");
        PickupSlot slot = slot();
        List<OrderLine> lines = List.of(line(100, 1));

        assertThatThrownBy(() -> Order.create(null, CUSTOMER, bakery, slot, lines, PaymentMode.ON_SITE, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, null, bakery, slot, lines, PaymentMode.ON_SITE, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, CUSTOMER, null, slot, lines, PaymentMode.ON_SITE, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, CUSTOMER, bakery, null, lines, PaymentMode.ON_SITE, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, CUSTOMER, bakery, slot, lines, null, NOW))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Order.create(CHECKOUT_ID, CUSTOMER, bakery, slot, lines, PaymentMode.ON_SITE, null))
                .isInstanceOf(NullPointerException.class);
    }
}
