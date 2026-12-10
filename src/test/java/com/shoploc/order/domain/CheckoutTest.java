package com.shoploc.order.domain;

import static com.shoploc.order.domain.DomainFixtures.CUSTOMER;
import static com.shoploc.order.domain.DomainFixtures.NOW;
import static com.shoploc.order.domain.DomainFixtures.line;
import static com.shoploc.order.domain.DomainFixtures.order;
import static com.shoploc.order.domain.DomainFixtures.store;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CheckoutTest {

    private static final UUID CHECKOUT_ID = UUID.randomUUID();

    @Test
    void theTotalIsTheSumOfTheOrders() {
        Order bakery = order(CHECKOUT_ID, store("Bakery"), line(250, 2));
        Order butcher = order(CHECKOUT_ID, store("Butcher"), line(1000, 1));

        Checkout checkout = new Checkout(CHECKOUT_ID, CUSTOMER.id(), List.of(bakery, butcher), NOW);

        assertThat(checkout.totalCents()).isEqualTo(1500);
        assertThat(checkout.orders()).containsExactly(bakery, butcher);
    }

    @Test
    void refusesAnOrderOfAnotherCheckout() {
        List<Order> orders = List.of(order(UUID.randomUUID(), store("Bakery"), line(100, 1)));
        UUID customerId = CUSTOMER.id();

        assertThatThrownBy(() -> new Checkout(CHECKOUT_ID, customerId, orders, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesACheckoutWithoutOrders() {
        List<Order> noOrders = List.of();
        UUID customerId = CUSTOMER.id();

        assertThatThrownBy(() -> new Checkout(CHECKOUT_ID, customerId, noOrders, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theFingerprintIsAHexSha256ThatDependsOnWhatWasOrdered() {
        Store bakery = store("Bakery");
        OrderLine bread = line(250, 2);
        Checkout first = new Checkout(CHECKOUT_ID, CUSTOMER.id(), List.of(order(CHECKOUT_ID, bakery, bread)), NOW);
        Checkout sameContent = new Checkout(CHECKOUT_ID, CUSTOMER.id(), List.of(order(CHECKOUT_ID, bakery, bread)), NOW);
        Checkout otherQuantity = new Checkout(CHECKOUT_ID, CUSTOMER.id(),
                List.of(order(CHECKOUT_ID, bakery, new OrderLine(bread.articleId(), "Bread", 250, 3, true))), NOW);

        assertThat(first.fingerprint()).matches("[0-9a-f]{64}");
        assertThat(first.fingerprint()).isEqualTo(sameContent.fingerprint());
        assertThat(first.fingerprint()).isNotEqualTo(otherQuantity.fingerprint());
    }
}
