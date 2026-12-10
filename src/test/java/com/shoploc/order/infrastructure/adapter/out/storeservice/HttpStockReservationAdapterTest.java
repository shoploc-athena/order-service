package com.shoploc.order.infrastructure.adapter.out.storeservice;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Customer;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderLine;
import com.shoploc.order.domain.PaymentMode;
import com.shoploc.order.domain.PickupSlot;
import com.shoploc.order.domain.Store;
import com.shoploc.order.domain.exception.InsufficientStockException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpStockReservationAdapterTest {

    private static final String BASE = "http://store-service";
    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Store STORE = new Store(UUID.randomUUID(), "Bakery");

    private MockRestServiceServer server;
    private HttpStockReservationAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new HttpStockReservationAdapter(builder.build());
    }

    private static Order orderWith(OrderLine... lines) {
        return Order.create(UUID.randomUUID(), new Customer(UUID.randomUUID(), "Client"), STORE,
                new PickupSlot(NOW.plusSeconds(3600), NOW.plusSeconds(5400)), List.of(lines), PaymentMode.ON_SITE, NOW);
    }

    private static OrderLine product(int quantity) {
        return new OrderLine(UUID.randomUUID(), "Bread", 250, quantity, true);
    }

    private static String reservationUrl(OrderLine line) {
        return BASE + "/api/stores/" + STORE.id() + "/articles/" + line.articleId() + "/stock/reservations";
    }

    private static String problem(String code) {
        return "{\"type\":\"about:blank\",\"status\":409,\"code\":\"" + code + "\"}";
    }

    @Test
    void reservesEachProductWithTheOrderIdAndSkipsServices() {
        OrderLine bread = product(2);
        OrderLine wrapping = new OrderLine(UUID.randomUUID(), "Gift wrapping", 100, 1, false);
        Order order = orderWith(bread, wrapping);
        server.expect(requestTo(reservationUrl(bread)))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"orderId\":\"" + order.id() + "\",\"quantity\":2}"))
                .andRespond(withSuccess("{\"status\":\"RESERVED\"}", MediaType.APPLICATION_JSON));
        server.expect(never(), requestTo(reservationUrl(wrapping)));

        assertThatCode(() -> adapter.reserve(order)).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void listsEveryArticleWithoutEnoughStock() {
        OrderLine bread = product(10);
        OrderLine cake = product(1);
        OrderLine pie = product(5);
        Order order = orderWith(bread, cake, pie);
        server.expect(requestTo(reservationUrl(bread))).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem("INSUFFICIENT_STOCK")));
        server.expect(requestTo(reservationUrl(cake))).andRespond(withSuccess());
        server.expect(requestTo(reservationUrl(pie))).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem("INSUFFICIENT_STOCK")));

        assertThatThrownBy(() -> adapter.reserve(order))
                .isInstanceOfSatisfying(InsufficientStockException.class,
                        e -> assertThat(e.getArticleIds()).containsExactly(bread.articleId(), pie.articleId()));
    }

    @Test
    void anotherConflictMeansUnavailable() {
        OrderLine bread = product(1);
        server.expect(requestTo(reservationUrl(bread))).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem("STALE_STOCK_VERSION")));
        Order order = orderWith(bread);

        assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
    }

    @Test
    void aConflictWithoutReadableBodyMeansUnavailable() {
        OrderLine bread = product(1);
        server.expect(requestTo(reservationUrl(bread))).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.TEXT_PLAIN).body("conflict"));
        Order order = orderWith(bread);

        assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
    }

    @Test
    void aServerErrorMeansUnavailable() {
        OrderLine bread = product(1);
        server.expect(requestTo(reservationUrl(bread))).andRespond(withServerError());
        Order order = orderWith(bread);

        assertThatThrownBy(() -> adapter.reserve(order))
                .isInstanceOf(StoreServiceUnavailableException.class)
                .hasMessageContaining(bread.articleId().toString());
    }

    @Test
    void aNetworkErrorMeansUnavailable() {
        OrderLine bread = product(1);
        server.expect(requestTo(reservationUrl(bread))).andRespond(request -> {
            throw new IOException("Connection refused");
        });
        Order order = orderWith(bread);

        assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
    }
}
