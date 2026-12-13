package com.shoploc.order.infrastructure.adapter.out.storeservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Duration;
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
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpStockReservationAdapterTest {

    private static final String BASE = "http://store-service";
    private static final String RESERVE_URL = BASE + "/internal/stock-reservations";
    private static final String API_KEY = "test-internal-key-for-unit-tests-only-0123";
    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Store STORE = new Store(UUID.randomUUID(), "Bakery");

    private MockRestServiceServer server;
    private HttpStockReservationAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        ShoplocProperties properties = new ShoplocProperties("lille",
                new ShoplocProperties.Jwt("test-secret-for-unit-tests-only-0123456789"),
                new ShoplocProperties.Orders(30), new ShoplocProperties.Payments(false),
                new ShoplocProperties.StoreService(BASE, Duration.ofSeconds(2), API_KEY));
        adapter = new HttpStockReservationAdapter(builder.build(), properties);
    }

    private static Order orderWith(OrderLine... lines) {
        return Order.create(UUID.randomUUID(), new Customer(UUID.randomUUID(), "Client"), STORE,
                new PickupSlot(NOW.plusSeconds(3600), NOW.plusSeconds(5400)), List.of(lines), PaymentMode.ON_SITE, NOW);
    }

    private static OrderLine product(int quantity) {
        return new OrderLine(UUID.randomUUID(), "Bread", 250, quantity, true);
    }

    private static OrderLine service() {
        return new OrderLine(UUID.randomUUID(), "Gift wrapping", 100, 1, false);
    }

    private static String releaseUrl(Order order) {
        return RESERVE_URL + "/" + order.id() + "/release";
    }

    /** Same shape as the store-service answer (OpenAPI example of GLOP-168). */
    private static String insufficientStock(UUID... articleIds) {
        StringBuilder articles = new StringBuilder();
        for (UUID id : articleIds) {
            articles.append(articles.isEmpty() ? "" : ",")
                    .append("{\"articleId\":\"").append(id).append("\",\"requested\":3,\"available\":1}");
        }
        return """
                {"type":"about:blank","title":"Conflict","status":409,
                "detail":"Not enough stock for %d article(s): nothing was reserved",
                "instance":"/internal/stock-reservations","code":"INSUFFICIENT_STOCK","articles":[%s]}"""
                .formatted(articleIds.length, articles);
    }

    private static String problem(int status, String code) {
        return "{\"type\":\"about:blank\",\"status\":" + status + ",\"code\":\"" + code + "\"}";
    }

    @Nested
    class Reserve {

        @Test
        void sendsOneCallWithTheKeyAndOnlyTheProducts() {
            OrderLine bread = product(2);
            OrderLine cake = product(1);
            Order order = orderWith(bread, service(), cake);
            server.expect(once(), requestTo(RESERVE_URL))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpStockReservationAdapter.API_KEY_HEADER, API_KEY))
                    .andExpect(content().json("""
                            {"orderId":"%s","lines":[
                              {"articleId":"%s","quantity":2},
                              {"articleId":"%s","quantity":1}]}"""
                            .formatted(order.id(), bread.articleId(), cake.articleId()), true))
                    .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{}"));

            assertThatCode(() -> adapter.reserve(order)).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderAlreadyReservedIsASuccess() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThatCode(() -> adapter.reserve(order)).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderWithOnlyServicesCallsNothing() {
            Order order = orderWith(service());
            server.expect(never(), anything());

            assertThatCode(() -> adapter.reserve(order)).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void listsEveryArticleWithoutEnoughStock() {
            OrderLine bread = product(10);
            OrderLine cake = product(1);
            OrderLine pie = product(5);
            Order order = orderWith(bread, cake, pie);
            server.expect(once(), requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(insufficientStock(bread.articleId(), pie.articleId())));

            assertThatThrownBy(() -> adapter.reserve(order))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(bread.articleId(), pie.articleId()));
            server.verify();
        }

        @Test
        void unknownArticlesAreUnavailable() {
            OrderLine bread = product(1);
            Order order = orderWith(bread);
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body("{\"status\":404,\"code\":\"ARTICLE_NOT_FOUND\",\"articles\":[{\"articleId\":\""
                            + bread.articleId() + "\"}]}"));

            assertThatThrownBy(() -> adapter.reserve(order))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(bread.articleId()));
        }

        @Test
        void aProblemWithoutArticlesGivesAnEmptyList() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, "INSUFFICIENT_STOCK")));

            assertThatThrownBy(() -> adapter.reserve(order))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            e -> assertThat(e.getArticleIds()).isEmpty());
        }

        @ParameterizedTest
        @ValueSource(strings = {"STALE_STOCK_VERSION", "RESERVATION_MISMATCH", "NOT_A_PRODUCT"})
        void anotherConflictMeansUnavailable(String code) {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, code)));

            assertThatThrownBy(() -> adapter.reserve(order))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(order.id().toString());
        }

        @Test
        void aWrongKeyMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"status\":401}"));

            assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void anErrorWithoutReadableBodyMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.TEXT_PLAIN).body("conflict"));

            assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void aServerErrorMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withServerError());

            assertThatThrownBy(() -> adapter.reserve(order))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(order.id().toString());
        }

        @Test
        void aNetworkErrorMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(request -> {
                throw new IOException("Connection refused");
            });

            assertThatThrownBy(() -> adapter.reserve(order)).isInstanceOf(StoreServiceUnavailableException.class);
        }
    }

    @Nested
    class Release {

        @Test
        void releasesTheOrderWithTheKey() {
            Order order = orderWith(product(1));
            server.expect(once(), requestTo(releaseUrl(order)))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpStockReservationAdapter.API_KEY_HEADER, API_KEY))
                    .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThatCode(() -> adapter.release(order.id())).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderWithoutReservationIsIgnored() {
            Order order = orderWith(product(1));
            server.expect(requestTo(releaseUrl(order))).andRespond(withStatus(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(404, "RESERVATION_NOT_FOUND")));

            assertThatCode(() -> adapter.release(order.id())).doesNotThrowAnyException();
        }

        @Test
        void anotherClientErrorMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(releaseUrl(order))).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, "INVALID_RESERVATION_STATE")));

            assertThatThrownBy(() -> adapter.release(order.id()))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(order.id().toString());
        }

        @Test
        void aServerErrorMeansUnavailable() {
            Order order = orderWith(product(1));
            server.expect(requestTo(releaseUrl(order))).andRespond(withServerError());

            assertThatThrownBy(() -> adapter.release(order.id())).isInstanceOf(StoreServiceUnavailableException.class);
        }
    }
}
