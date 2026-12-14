package com.shoploc.order.infrastructure.adapter.in.web;

import static com.shoploc.order.support.TestTokens.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;
import com.shoploc.order.domain.Store;
import com.shoploc.order.domain.exception.CartModifiedException;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * /api/cart from the HTTP request to the database rows, on the Lille instance, then the cart -> order journey.
 * Only the store-service ports are replaced by mocks (their HTTP adapters have their own tests).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CartApiIntegrationTest {

    private static final String LILLE = "lille";

    private static final Store BAKERY = new Store(UUID.randomUUID(), "Bakery");
    private static final Store BUTCHER = new Store(UUID.randomUUID(), "Butcher");
    private static final Article BREAD = new Article(UUID.randomUUID(), "Bread", 250, true, true);
    private static final Article CROISSANT = new Article(UUID.randomUUID(), "Croissant", 120, true, true);
    private static final Article SOLD_OUT_CAKE = new Article(UUID.randomUUID(), "Cake", 900, true, false);
    private static final Article STEAK = new Article(UUID.randomUUID(), "Steak", 1200, true, true);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CartPort carts;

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
        when(catalog.findPublishedArticles(BAKERY.id())).thenReturn(List.of(BREAD, CROISSANT, SOLD_OUT_CAKE));
        when(catalog.findPublishedArticles(BUTCHER.id())).thenReturn(List.of(STEAK));
    }

    // ---------- helpers ----------

    private ResultActions call(MockHttpServletRequestBuilder request, UUID customer, String role) throws Exception {
        return mvc.perform(request.header("Authorization", bearer(customer, LILLE, role)));
    }

    private ResultActions asCustomer(MockHttpServletRequestBuilder request) throws Exception {
        return call(request, customerId, "CUSTOMER");
    }

    private static MockHttpServletRequestBuilder addItem(Store store, Article article, int quantity) {
        return post("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content("""
                {"storeId":"%s","articleId":"%s","quantity":%d}""".formatted(store.id(), article.id(), quantity));
    }

    private static MockHttpServletRequestBuilder changeQuantity(Article article, int quantity) {
        return put("/api/cart/items/{articleId}", article.id()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + quantity + "}");
    }

    /** One pickup slot per store, in one hour. */
    private static MockHttpServletRequestBuilder createOrder(Store... stores) {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        String slots = Arrays.stream(stores)
                .map(store -> """
                        {"storeId":"%s","pickupSlotStart":"%s","pickupSlotEnd":"%s"}"""
                        .formatted(store.id(), start, start.plus(30, ChronoUnit.MINUTES)))
                .collect(Collectors.joining(","));
        return post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{\"slots\":[" + slots + "],\"paymentMode\":\"ON_SITE\"}");
    }

    private List<Integer> storedQuantities() {
        return jdbc.queryForList("""
                SELECT i.quantity FROM cart_item i JOIN cart c ON c.id = i.cart_id
                WHERE c.customer_id = ? ORDER BY i.quantity""", Integer.class, customerId);
    }

    private int count(String table) {
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return rows == null ? 0 : rows;
    }

    // ---------- security ----------

    @Nested
    class Security {

        @Test
        void withoutTokenTheAnswerIs401() throws Exception {
            mvc.perform(get("/api/cart"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        @Test
        void aMerchantGets403() throws Exception {
            call(addItem(BAKERY, BREAD, 1), customerId, "MERCHANT")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            assertThat(count("cart")).isZero();
        }

        @Test
        void aParisTokenIsRefusedByTheLilleInstanceAndNothingIsWritten() throws Exception {
            mvc.perform(addItem(BAKERY, BREAD, 1).header("Authorization", bearer(customerId, "paris", "CUSTOMER")))
                    .andExpect(status().isUnauthorized());
            assertThat(count("cart")).isZero();
        }

        @Test
        void aCustomerOnlySeesTheirOwnCart() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 1)).andExpect(status().isOk());
            UUID otherCustomer = UUID.randomUUID();

            call(get("/api/cart"), otherCustomer, "CUSTOMER")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)));
            call(delete("/api/cart/items/{articleId}", BREAD.id()), otherCustomer, "CUSTOMER")
                    .andExpect(status().isOk());

            assertThat(storedQuantities()).containsExactly(1);
        }
    }

    // ---------- read and change ----------

    @Nested
    class ReadAndChange {

        @Test
        void aNewCustomerHasAnEmptyCart() throws Exception {
            asCustomer(get("/api/cart"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(jsonPath("$.totalCents").value(0));
        }

        @Test
        void addingAnArticleStoresItAndReturnsTheCartWithTheStorePrice() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].articleId").value(BREAD.id().toString()))
                    .andExpect(jsonPath("$.items[0].storeId").value(BAKERY.id().toString()))
                    .andExpect(jsonPath("$.items[0].name").value("Bread"))
                    .andExpect(jsonPath("$.items[0].unitPriceCents").value(250))
                    .andExpect(jsonPath("$.items[0].lineTotalCents").value(500))
                    .andExpect(jsonPath("$.items[0].available").value(true))
                    .andExpect(jsonPath("$.totalCents").value(500));

            asCustomer(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(1)));
            assertThat(storedQuantities()).containsExactly(2);
        }

        @Test
        void addingTheSameArticleAgainSumsTheQuantities() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 2));
            asCustomer(addItem(BAKERY, BREAD, 3))
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].quantity").value(5));
        }

        @Test
        void changesTheQuantity() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 1));

            asCustomer(changeQuantity(BREAD, 4))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCents").value(1000));
            assertThat(storedQuantities()).containsExactly(4);
        }

        @Test
        void removesAnArticle() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 1));
            asCustomer(addItem(BAKERY, CROISSANT, 2));

            asCustomer(delete("/api/cart/items/{articleId}", BREAD.id()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].name").value("Croissant"));
            assertThat(storedQuantities()).containsExactly(2);
        }

        @Test
        void anArticleUnpublishedAfterTheAddIsShownAsUnavailable() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 1));
            when(catalog.findPublishedArticles(BAKERY.id())).thenReturn(List.of());

            asCustomer(get("/api/cart"))
                    .andExpect(jsonPath("$.items[0].available").value(false))
                    .andExpect(jsonPath("$.items[0].unitPriceCents").doesNotExist())
                    .andExpect(jsonPath("$.totalCents").value(0));
        }
    }

    // ---------- refused changes ----------

    @Nested
    class RefusedChanges {

        @Test
        void anArticleNotSoldByTheGivenStoreGives409() throws Exception {
            asCustomer(addItem(BUTCHER, BREAD, 1))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ARTICLES_UNAVAILABLE"))
                    .andExpect(jsonPath("$.articleIds[0]").value(BREAD.id().toString()));
            assertThat(count("cart_item")).isZero();
        }

        @Test
        void anArticleOutOfStockGives409() throws Exception {
            asCustomer(addItem(BAKERY, SOLD_OUT_CAKE, 1))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
            assertThat(count("cart_item")).isZero();
        }

        @Test
        void aPriceSentByTheClientIsRefused() throws Exception {
            String withPrice = """
                    {"storeId":"%s","articleId":"%s","quantity":1,"priceCents":1}""".formatted(BAKERY.id(), BREAD.id());

            asCustomer(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content(withPrice))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_BODY"));
        }

        @Test
        void missingFieldsAndInvalidQuantitiesAreListed() throws Exception {
            asCustomer(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[*].field",
                            containsInAnyOrder("articleId", "quantity", "storeId")));
        }

        @Test
        void aSumAboveTheMaximumGives400() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, CartItem.MAX_QUANTITY));

            asCustomer(addItem(BAKERY, BREAD, 1))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
            assertThat(storedQuantities()).containsExactly(CartItem.MAX_QUANTITY);
        }

        @Test
        void changingAnArticleThatIsNotInTheCartGives404() throws Exception {
            asCustomer(changeQuantity(BREAD, 2))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CART_ITEM_NOT_FOUND"));
        }

        @Test
        void anArticleIdThatIsNotAUuidGives400() throws Exception {
            asCustomer(delete("/api/cart/items/not-a-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        }

        @Test
        void storeServiceDownGives503AndKeepsTheCart() throws Exception {
            when(catalog.findPublishedArticles(BAKERY.id()))
                    .thenThrow(new StoreServiceUnavailableException("down", null));

            asCustomer(addItem(BAKERY, BREAD, 1))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("STORE_SERVICE_UNAVAILABLE"));
            assertThat(count("cart_item")).isZero();
        }

        /**
         * Review of PR #8: the add of the steak is answered 503 because the bakery (the other store of the cart)
         * cannot be priced. The steak must not be saved, so the retry gives 1 steak, not 2.
         */
        @Test
        void aRetryAfterA503DoesNotAddTheQuantityTwice() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 2)).andExpect(status().isOk());
            List<Article> bakeryArticles = catalog.findPublishedArticles(BAKERY.id());
            doThrow(new StoreServiceUnavailableException("down", null)).when(catalog).findPublishedArticles(BAKERY.id());

            asCustomer(addItem(BUTCHER, STEAK, 1)).andExpect(status().isServiceUnavailable());
            assertThat(storedQuantities()).containsExactly(2);

            doReturn(bakeryArticles).when(catalog).findPublishedArticles(BAKERY.id());
            asCustomer(addItem(BUTCHER, STEAK, 1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.totalCents").value(2 * 250 + 1200));
            assertThat(storedQuantities()).containsExactly(1, 2);
        }
    }

    // ---------- cart -> order ----------

    @Nested
    class CartToOrder {

        @Test
        void aCartFilledThroughTheApiBecomesAnOrderAndIsEmptied() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 2)).andExpect(status().isOk());
            asCustomer(addItem(BAKERY, CROISSANT, 1)).andExpect(status().isOk());

            asCustomer(createOrder(BAKERY))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.totalCents").value(620))
                    .andExpect(jsonPath("$.orders", hasSize(1)))
                    .andExpect(jsonPath("$.orders[0].lines", hasSize(2)));

            asCustomer(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(0)));
            assertThat(count("customer_order")).isEqualTo(1);
        }

        /** Review of PR #8: the several-stores journey must work through the API, without writing in the database. */
        @Test
        void aCartOfTwoStoresFilledThroughTheApiGivesOneOrderPerStore() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 2)).andExpect(status().isOk());
            asCustomer(addItem(BUTCHER, STEAK, 1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(2)))
                    .andExpect(jsonPath("$.totalCents").value(500 + 1200));

            asCustomer(createOrder(BAKERY, BUTCHER))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orders", hasSize(2)))
                    .andExpect(jsonPath("$.totalCents").value(1700));

            asCustomer(get("/api/cart")).andExpect(jsonPath("$.items", hasSize(0)));
            assertThat(count("order_checkout")).isEqualTo(1);
            assertThat(count("customer_order")).isEqualTo(2);
        }

        /** Review of PR #8: an article added while the order is created must not be deleted without being ordered. */
        @Test
        void anArticleAddedDuringTheOrderCreationIsKeptAndTheOrderIsRefused() throws Exception {
            asCustomer(addItem(BAKERY, BREAD, 1));
            // The customer adds a croissant from another tab while the stock is being reserved
            doAnswer(invocation -> asCustomer(addItem(BAKERY, CROISSANT, 1)).andExpect(status().isOk()))
                    .when(stockReservation).reserve(any());

            asCustomer(createOrder(BAKERY))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CART_MODIFIED"));

            assertThat(count("customer_order")).isZero();
            assertThat(count("order_checkout")).isZero();
            assertThat(storedQuantities()).containsExactly(1, 1);
        }
    }

    // ---------- optimistic locking ----------

    @Test
    void aSaveBasedOnAnOldVersionIsRefused() {
        carts.save(Cart.empty(customerId).add(new CartItem(BAKERY.id(), BREAD.id(), 1)));
        Cart readByTab1 = carts.findByCustomerId(customerId).orElseThrow();
        Cart readByTab2 = carts.findByCustomerId(customerId).orElseThrow();

        carts.save(readByTab1.changeQuantity(BREAD.id(), 3));
        Cart staleChange = readByTab2.remove(BREAD.id());

        assertThatThrownBy(() -> carts.save(staleChange)).isInstanceOf(CartModifiedException.class);
        assertThat(storedQuantities()).containsExactly(3);
    }

    @Test
    void twoFirstAddsWithTheSameEmptyCartCreateOnlyOneCart() {
        carts.save(Cart.empty(customerId).add(new CartItem(BAKERY.id(), BREAD.id(), 1)));
        Cart secondFirstAdd = Cart.empty(customerId).add(new CartItem(BAKERY.id(), CROISSANT.id(), 1));

        assertThatThrownBy(() -> carts.save(secondFirstAdd)).isInstanceOf(CartModifiedException.class);
        assertThat(count("cart")).isEqualTo(1);
    }

    // ---------- contract ----------

    @Test
    void theOpenApiContractDescribesTheEndpoints() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/cart'].get.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items/{articleId}'].put.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items/{articleId}'].delete.responses['401']").exists());
    }
}
