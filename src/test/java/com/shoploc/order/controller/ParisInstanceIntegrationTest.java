package com.shoploc.order.controller;

import static com.shoploc.order.support.TestTokens.bearer;
import static com.shoploc.order.support.TestTokens.restrictedBearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.client.CatalogArticle;
import com.shoploc.order.client.CatalogStore;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The same service started as the Paris instance. With CreateOrderApiIntegrationTest (Lille instance),
 * it shows that each city only serves its own customers: a Lille token can never create or reach
 * an order on the Paris instance, and the other way round.
 */
@SpringBootTest(properties = "shoploc.city=paris")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ParisInstanceIntegrationTest {

    private static final CatalogStore PARIS_BAKERY = new CatalogStore(UUID.randomUUID(), "Boulangerie de Paris");
    private static final CatalogArticle BAGUETTE = new CatalogArticle(UUID.randomUUID(), "Baguette", 130, true, true);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private StoreServiceClient storeService;


    private UUID customerId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE TABLE order_status_history, order_line, customer_order, order_checkout, cart_item, cart CASCADE");
        customerId = UUID.randomUUID();
        UUID cartId = UUID.randomUUID();
        jdbc.update("INSERT INTO cart (id, customer_id) VALUES (?, ?)", cartId, customerId);
        jdbc.update("INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) VALUES (?, ?, ?, ?, 1)",
                UUID.randomUUID(), cartId, PARIS_BAKERY.id(), BAGUETTE.id());
        when(storeService.findActiveStore(PARIS_BAKERY.id())).thenReturn(Optional.of(PARIS_BAKERY));
        when(storeService.findPublishedArticles(PARIS_BAKERY.id())).thenReturn(List.of(BAGUETTE));
    }

    private static String body() {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        return """
                {"slots":[{"storeId":"%s","pickupSlotStart":"%s","pickupSlotEnd":"%s"}],"paymentMode":"ON_SITE"}"""
                .formatted(PARIS_BAKERY.id(), start, start.plus(30, ChronoUnit.MINUTES));
    }

    @Test
    void aParisCustomerCanOrderOnTheParisInstance() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body())
                        .header("Authorization", bearer(customerId, "paris", "CUSTOMER")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orders[0].storeName").value("Boulangerie de Paris"));
    }

    @Test
    void aLilleTokenIsRefusedByTheParisInstance() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body())
                        .header("Authorization", bearer(customerId, "lille", "CUSTOMER")))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class)).isZero();
    }

    @Test
    void aParisCustomerReadsTheirCartOnTheParisInstanceButALilleTokenCannot() throws Exception {
        mvc.perform(get("/api/cart").header("Authorization", bearer(customerId, "paris", "CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("Baguette"));

        mvc.perform(get("/api/cart").header("Authorization", bearer(customerId, "lille", "CUSTOMER")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aRestrictedParisTokenIsRefusedWithPasswordChangeRequiredAndARestrictedLilleTokenWith401() throws Exception {
        mvc.perform(get("/api/cart").header("Authorization", restrictedBearer(customerId, "paris", "CUSTOMER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        // The city check comes first: a Lille token stays a 401 on the Paris instance, restricted or not
        mvc.perform(get("/api/cart").header("Authorization", restrictedBearer(customerId, "lille", "CUSTOMER")))
                .andExpect(status().isUnauthorized());
    }
}
