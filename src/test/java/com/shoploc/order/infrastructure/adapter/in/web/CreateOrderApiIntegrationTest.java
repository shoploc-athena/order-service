package com.shoploc.order.infrastructure.adapter.in.web;

import static com.shoploc.order.support.TestTokens.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Store;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.support.TestTokens;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * POST /api/orders from the HTTP request to the database rows, on the Lille instance.
 * Only the store-service ports are replaced by mocks (their HTTP adapters have their own tests).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CreateOrderApiIntegrationTest {

    private static final String LILLE = "lille";
    private static final String PARIS = "paris";

    private static final Store BAKERY = new Store(UUID.randomUUID(), "Bakery");
    private static final Store BUTCHER = new Store(UUID.randomUUID(), "Butcher");
    private static final Article BREAD = new Article(UUID.randomUUID(), "Bread", 250, true, true);
    private static final Article STEAK = new Article(UUID.randomUUID(), "Steak", 1200, true, true);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CatalogPort catalog;

    @MockitoBean
    private StockReservationPort stockReservation;

    private UUID customerId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE TABLE order_status_history, order_line, customer_order, order_checkout, cart_item, cart CASCADE");
        customerId = UUID.randomUUID();
        when(catalog.findActiveStore(BAKERY.id())).thenReturn(Optional.of(BAKERY));
        when(catalog.findActiveStore(BUTCHER.id())).thenReturn(Optional.of(BUTCHER));
        when(catalog.findPublishedArticles(BAKERY.id())).thenReturn(List.of(BREAD));
        when(catalog.findPublishedArticles(BUTCHER.id())).thenReturn(List.of(STEAK));
    }

    // ---------- helpers ----------

    private void cartOf(UUID customer, Object[]... storeArticleQuantity) {
        UUID cartId = UUID.randomUUID();
        jdbc.update("INSERT INTO cart (id, customer_id) VALUES (?, ?)", cartId, customer);
        for (Object[] item : storeArticleQuantity) {
            jdbc.update("INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), cartId, item[0], item[1], item[2]);
        }
    }

    private static Object[] item(Store store, Article article, int quantity) {
        return new Object[] {store.id(), article.id(), quantity};
    }

    private static String slot(Store store, Instant start) {
        return """
                {"storeId":"%s","pickupSlotStart":"%s","pickupSlotEnd":"%s"}"""
                .formatted(store.id(), start, start.plus(30, ChronoUnit.MINUTES));
    }

    private static Instant inOneHour() {
        return Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    }

    private static String body(String paymentMode, String... slots) {
        return "{\"slots\":[" + String.join(",", slots) + "],\"paymentMode\":\"" + paymentMode + "\"}";
    }

    private ResultActions postOrder(String authorization, String json) throws Exception {
        var request = post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(json);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request);
    }

    private ResultActions postAsCustomer(String json) throws Exception {
        return postOrder(bearer(customerId, LILLE, "CUSTOMER"), json);
    }

    private int count(String table) {
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return rows == null ? 0 : rows;
    }

    private int cartItemsOf(UUID customer) {
        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM cart_item i JOIN cart c ON c.id = i.cart_id WHERE c.customer_id = ?",
                Integer.class, customer);
        return rows == null ? 0 : rows;
    }

    private void assertNoOrderAndCartKept(int expectedCartItems) {
        assertThat(count("customer_order")).isZero();
        assertThat(count("order_checkout")).isZero();
        assertThat(cartItemsOf(customerId)).isEqualTo(expectedCartItems);
    }

    // ---------- security ----------

    @Test
    void withoutTokenTheAnswerIs401() throws Exception {
        postOrder(null, body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void aMerchantGets403() throws Exception {
        postOrder(bearer(customerId, LILLE, "MERCHANT"), body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void aParisTokenIsRefusedByTheLilleInstanceAndNothingIsWritten() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));

        postOrder(bearer(customerId, PARIS, "CUSTOMER"), body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isUnauthorized());

        assertNoOrderAndCartKept(1);
    }

    // ---------- success ----------

    @Test
    void aCartOfTwoStoresGivesTwoOrdersOfTheSameCheckoutAndEmptiesTheCart() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 2), item(BUTCHER, STEAK, 1));

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour()), slot(BUTCHER, inOneHour())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.checkoutId").isNotEmpty())
                .andExpect(jsonPath("$.totalCents").value(1700))
                .andExpect(jsonPath("$.orders", hasSize(2)))
                .andExpect(jsonPath("$.orders[*].storeName", containsInAnyOrder("Bakery", "Butcher")))
                .andExpect(jsonPath("$.orders[*].status", containsInAnyOrder("CONFIRMED", "CONFIRMED")))
                .andExpect(jsonPath("$.orders[*].paymentStatus", containsInAnyOrder("TO_PAY", "TO_PAY")))
                .andExpect(jsonPath("$.orders[0].pickupCode", matchesPattern("\\d{6}")))
                .andExpect(jsonPath("$.orders[0].pickupSlotStart").isNotEmpty())
                .andExpect(jsonPath("$.orders[0].lines[0].unitPriceCents").isNumber());

        assertThat(count("order_checkout")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT checkout_id) FROM customer_order", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status, payment_status, payment_mode, customer_id FROM customer_order"))
                .hasSize(2)
                .allSatisfy(row -> {
                    assertThat(row.get("status")).isEqualTo("CONFIRMED");
                    assertThat(row.get("payment_status")).isEqualTo("TO_PAY");
                    assertThat(row.get("payment_mode")).isEqualTo("ON_SITE");
                    assertThat(row.get("customer_id")).isEqualTo(customerId);
                });
        assertThat(jdbc.queryForObject("SELECT SUM(total_amount) FROM customer_order", Long.class)).isEqualTo(1700L);
        assertThat(count("order_line")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT to_status, actor_role FROM order_status_history"))
                .hasSize(2)
                .allSatisfy(row -> assertThat(row).containsEntry("to_status", "CONFIRMED")
                        .containsEntry("actor_role", "CUSTOMER"));
        assertThat(cartItemsOf(customerId)).isZero();
        assertThat(count("cart")).isEqualTo(1);
    }

    @Test
    void onlyTheCartOfTheAuthenticatedCustomerIsUsed() throws Exception {
        UUID otherCustomer = UUID.randomUUID();
        cartOf(otherCustomer, item(BAKERY, BREAD, 1));

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_CART"));

        assertThat(cartItemsOf(otherCustomer)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource(value = {"Alice,Alice", "'   ',Client", "NULL,Client"}, nullValues = "NULL")
    void theDisplayNameComesFromTheTokenOrFallsBackToClient(String nameClaim, String storedName) throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));

        postOrder("Bearer " + TestTokens.token(customerId, LILLE, "CUSTOMER", nameClaim),
                body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT customer_display_name FROM customer_order", String.class))
                .isEqualTo(storedName);
    }

    // ---------- 400 ----------

    @Test
    void anUnknownPropertyIsRefused() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));
        String withPrice = "{\"slots\":[" + slot(BAKERY, inOneHour()) + "],\"paymentMode\":\"ON_SITE\",\"total\":1}";

        postAsCustomer(withPrice)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BODY"));
        assertNoOrderAndCartKept(1);
    }

    @Test
    void missingFieldsAreListed() throws Exception {
        postAsCustomer("{\"slots\":[]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("paymentMode", "slots")));
    }

    @Test
    void anEmptyCartIsRefused() throws Exception {
        cartOf(customerId);

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_CART"));
    }

    @Test
    void aMissingSlotIsRefused() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PICKUP_SLOT"));
        assertNoOrderAndCartKept(2);
    }

    @Test
    void aSlotInThePastIsRefused() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));

        postAsCustomer(body("ON_SITE", slot(BAKERY, Instant.now().minus(2, ChronoUnit.HOURS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PICKUP_SLOT"));
        assertNoOrderAndCartKept(1);
    }

    // ---------- 404 / 409 / 422 / 503 ----------

    @Test
    void anInactiveStoreGives404() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));
        when(catalog.findActiveStore(BAKERY.id())).thenReturn(Optional.empty());

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
        assertNoOrderAndCartKept(1);
    }

    @Test
    void unpublishedArticlesGive409WithTheirList() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));
        when(catalog.findPublishedArticles(BAKERY.id())).thenReturn(List.of());

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ARTICLES_UNAVAILABLE"))
                .andExpect(jsonPath("$.articleIds[0]").value(BREAD.id().toString()));
        assertNoOrderAndCartKept(1);
    }

    @Test
    void insufficientStockGives409AndKeepsTheCart() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 99));
        doThrow(new InsufficientStockException(List.of(BREAD.id()))).when(stockReservation).reserve(any());

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.articleIds[0]").value(BREAD.id().toString()));
        assertNoOrderAndCartKept(1);
    }

    @Test
    void onlinePaymentGives422() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));

        postAsCustomer(body("ONLINE", slot(BAKERY, inOneHour())))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAYMENT_MODE_NOT_ALLOWED"));
        assertNoOrderAndCartKept(1);
    }

    @Test
    void storeServiceDownGives503AndKeepsTheCart() throws Exception {
        cartOf(customerId, item(BAKERY, BREAD, 1));
        doThrow(new StoreServiceUnavailableException("timeout", null)).when(stockReservation).reserve(any());

        postAsCustomer(body("ON_SITE", slot(BAKERY, inOneHour())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("STORE_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value("The store service is unavailable, please try again later"));
        assertNoOrderAndCartKept(1);
    }

    // ---------- contract ----------

    @Test
    void theOpenApiContractDescribesTheEndpoint() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/orders'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/orders'].post.responses['503']").exists());
    }
}
