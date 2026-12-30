package com.shoploc.order.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import com.shoploc.order.config.ShoplocProperties;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.StoreServiceUnavailableException;
import com.shoploc.order.exception.UnavailableArticlesException;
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

/** The HTTP contract with store-service, checked against a mock server (real JSON bodies of store-service). */
class StoreServiceClientTest {

    private static final String BASE = "http://store-service";
    private static final String RESERVE_URL = BASE + "/internal/stock-reservations";
    private static final String API_KEY = "test-internal-key-for-unit-tests-only-0123";
    private static final UUID STORE_ID = UUID.randomUUID();

    private MockRestServiceServer server;
    private StoreServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        ShoplocProperties properties = new ShoplocProperties("lille",
                new ShoplocProperties.Jwt("test-secret-for-unit-tests-only-0123456789"),
                new ShoplocProperties.Orders(30),
                new ShoplocProperties.StoreService(BASE, Duration.ofSeconds(2), API_KEY));
        client = new StoreServiceClient(builder.build(), properties);
    }

    private static String problem(int status, String code) {
        return "{\"type\":\"about:blank\",\"status\":" + status + ",\"code\":\"" + code + "\"}";
    }

    @Nested
    class Catalogue {

        private static String productsUrl(int page) {
            return BASE + "/api/products?storeId=" + STORE_ID + "&page=" + page + "&size=" + StoreServiceClient.PAGE_SIZE;
        }

        private static String product(UUID id, String type) {
            return """
                    {"id":"%s","storeId":"%s","storeName":"Bakery","name":"Bread","description":null,
                     "priceCents":250,"type":"%s","inStock":true,"images":[]}""".formatted(id, STORE_ID, type);
        }

        private static String page(List<String> products) {
            return "{\"content\":[" + String.join(",", products) + "],\"last\":true,\"totalElements\":"
                    + products.size() + "}";
        }

        @Test
        void readsAnActiveStoreAndIgnoresUnknownFields() {
            server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andExpect(method(HttpMethod.GET))
                    .andExpect(headerDoesNotExist("Authorization"))
                    .andExpect(headerDoesNotExist(StoreServiceClient.API_KEY_HEADER))
                    .andRespond(withSuccess("""
                            {"id":"%s","name":"Bakery","description":"Fresh bread","address":"1 rue de Lille",
                             "latitude":50.6,"longitude":3.0,"pickupExpiryDelayMin":30}""".formatted(STORE_ID),
                            MediaType.APPLICATION_JSON));

            assertThat(client.findActiveStore(STORE_ID)).contains(new CatalogStore(STORE_ID, "Bakery"));
            server.verify();
        }

        @Test
        void anUnknownOrDisabledStoreIsEmpty() {
            server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withResourceNotFound());

            assertThat(client.findActiveStore(STORE_ID)).isEmpty();
        }

        @Test
        void aServerErrorOnTheStoreMeansUnavailable() {
            server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withServerError());

            assertThatThrownBy(() -> client.findActiveStore(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void anEmptyStoreAnswerMeansUnavailable() {
            server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withSuccess());

            assertThatThrownBy(() -> client.findActiveStore(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void mapsProductsAndServices() {
            UUID breadId = UUID.randomUUID();
            UUID wrappingId = UUID.randomUUID();
            server.expect(requestTo(productsUrl(0)))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(headerDoesNotExist("Authorization"))
                    .andExpect(headerDoesNotExist(StoreServiceClient.API_KEY_HEADER))
                    .andRespond(withSuccess(page(List.of(product(breadId, "PRODUCT"), product(wrappingId, "SERVICE"))),
                            MediaType.APPLICATION_JSON));

            assertThat(client.findPublishedArticles(STORE_ID)).containsExactly(
                    new CatalogArticle(breadId, "Bread", 250, true, true),
                    new CatalogArticle(wrappingId, "Bread", 250, false, true));
        }

        @Test
        void aProductWithoutStockIsReadAsOutOfStock() {
            UUID id = UUID.randomUUID();
            server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(
                    page(List.of(product(id, "PRODUCT").replace("\"inStock\":true", "\"inStock\":false"))),
                    MediaType.APPLICATION_JSON));

            assertThat(client.findPublishedArticles(STORE_ID))
                    .containsExactly(new CatalogArticle(id, "Bread", 250, true, false));
        }

        @Test
        void readsTheNextPageWhileThePageIsFull() {
            List<String> fullPage = IntStream.range(0, StoreServiceClient.PAGE_SIZE)
                    .mapToObj(i -> product(UUID.randomUUID(), "PRODUCT")).toList();
            server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(page(fullPage), MediaType.APPLICATION_JSON));
            server.expect(requestTo(productsUrl(1))).andRespond(
                    withSuccess(page(List.of(product(UUID.randomUUID(), "PRODUCT"))), MediaType.APPLICATION_JSON));

            assertThat(client.findPublishedArticles(STORE_ID)).hasSize(StoreServiceClient.PAGE_SIZE + 1);
            server.verify();
        }

        @Test
        void aMissingInStockIsReadAsOutOfStockAndAnEmptyBodyAsNoArticle() {
            UUID id = UUID.randomUUID();
            server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(
                    "{\"content\":[{\"id\":\"" + id + "\",\"name\":\"Bread\",\"priceCents\":250,"
                            + "\"type\":\"PRODUCT\"}]}",
                    MediaType.APPLICATION_JSON));

            assertThat(client.findPublishedArticles(STORE_ID))
                    .containsExactly(new CatalogArticle(id, "Bread", 250, true, false));

            server.reset();
            server.expect(requestTo(productsUrl(0))).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
            assertThat(client.findPublishedArticles(STORE_ID)).isEmpty();
        }

        /** Review of PR #8: no order at a price of 0 (free articles are out of the scope of ShopLoc). */
        @ParameterizedTest
        @ValueSource(strings = {"", "\"priceCents\":null,", "\"priceCents\":0,", "\"priceCents\":-1,"})
        void aMissingZeroOrNegativePriceMeansUnavailable(String price) {
            UUID id = UUID.randomUUID();
            server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(
                    "{\"content\":[{\"id\":\"" + id + "\",\"name\":\"Bread\"," + price
                            + "\"type\":\"PRODUCT\",\"inStock\":true}]}",
                    MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> client.findPublishedArticles(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(id.toString());
        }

        @Test
        void aServerErrorOnTheProductsMeansUnavailable() {
            server.expect(requestTo(productsUrl(0))).andRespond(withServerError());

            assertThatThrownBy(() -> client.findPublishedArticles(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(STORE_ID.toString());
        }

        @Test
        void aNetworkFailureOnEitherPublicReadMeansUnavailable() {
            server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(request -> {
                throw new IOException("Connection refused");
            });
            server.expect(requestTo(productsUrl(0))).andRespond(request -> {
                throw new IOException("Connection refused");
            });

            assertThatThrownBy(() -> client.findActiveStore(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            assertThatThrownBy(() -> client.findPublishedArticles(STORE_ID))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            server.verify();
        }
    }

    @Nested
    class Reserve {

        private final UUID orderId = UUID.randomUUID();

        private static StockLine product(int quantity) {
            return new StockLine(UUID.randomUUID(), quantity);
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

        @Test
        void sendsOneCallWithTheKeyAndAllTheLines() {
            StockLine bread = product(2);
            StockLine cake = product(1);
            server.expect(once(), requestTo(RESERVE_URL))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(StoreServiceClient.API_KEY_HEADER, API_KEY))
                    .andExpect(headerDoesNotExist("Authorization"))
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("""
                            {"orderId":"%s","lines":[
                              {"articleId":"%s","quantity":2},
                              {"articleId":"%s","quantity":1}]}"""
                            .formatted(orderId, bread.articleId(), cake.articleId()), true))
                    .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{}"));

            assertThatCode(() -> client.reserveStock(orderId, List.of(bread, cake))).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderAlreadyReservedIsASuccess() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThatCode(() -> client.reserveStock(orderId, lines)).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderWithoutProductCallsNothing() {
            server.expect(never(), anything());

            assertThatCode(() -> client.reserveStock(orderId, List.of())).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void listsEveryArticleWithoutEnoughStock() {
            StockLine bread = product(10);
            StockLine cake = product(1);
            StockLine pie = product(5);
            List<StockLine> lines = List.of(bread, cake, pie);
            server.expect(once(), requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(insufficientStock(bread.articleId(), pie.articleId())));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(bread.articleId(), pie.articleId()));
            server.verify();
        }

        @Test
        void unknownArticlesAreUnavailable() {
            StockLine bread = product(1);
            List<StockLine> lines = List.of(bread);
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body("{\"status\":404,\"code\":\"ARTICLE_NOT_FOUND\",\"articles\":[{\"articleId\":\""
                            + bread.articleId() + "\"}]}"));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(bread.articleId()));
        }

        @Test
        void aProblemWithoutArticlesGivesAnEmptyList() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, "INSUFFICIENT_STOCK")));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            e -> assertThat(e.getArticleIds()).isEmpty());
        }

        @ParameterizedTest
        @ValueSource(strings = {"STALE_STOCK_VERSION", "RESERVATION_MISMATCH", "NOT_A_PRODUCT"})
        void anotherConflictMeansUnavailable(String code) {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, code)));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(orderId.toString());
        }

        @Test
        void aWrongKeyMeansUnavailable() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"status\":401}"));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void anErrorWithoutReadableBodyMeansUnavailable() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.TEXT_PLAIN).body("conflict"));

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void aServerErrorMeansUnavailable() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(withServerError());

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(orderId.toString());
        }

        @Test
        void aNetworkErrorMeansUnavailable() {
            List<StockLine> lines = List.of(product(1));
            server.expect(requestTo(RESERVE_URL)).andRespond(request -> {
                throw new IOException("Connection refused");
            });

            assertThatThrownBy(() -> client.reserveStock(orderId, lines))
                    .isInstanceOf(StoreServiceUnavailableException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"VALIDATION_ERROR", "INVALID_BODY", "DUPLICATE_ARTICLE"})
        void anInvalidRequestMeansUnavailable(String code) {
            server.expect(requestTo(RESERVE_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(400, code)));

            assertThatThrownBy(() -> client.reserveStock(orderId, List.of(product(1))))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            server.verify();
        }
    }

    @Nested
    class Release {

        private final UUID orderId = UUID.randomUUID();
        private final String releaseUrl = RESERVE_URL + "/" + orderId + "/release";

        @Test
        void releasesTheOrderWithTheKey() {
            server.expect(once(), requestTo(releaseUrl))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(StoreServiceClient.API_KEY_HEADER, API_KEY))
                    .andExpect(headerDoesNotExist("Authorization"))
                    .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThatCode(() -> client.releaseStock(orderId)).doesNotThrowAnyException();
            server.verify();
        }

        @Test
        void anOrderWithoutReservationIsIgnored() {
            server.expect(requestTo(releaseUrl)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(404, "RESERVATION_NOT_FOUND")));

            assertThatCode(() -> client.releaseStock(orderId)).doesNotThrowAnyException();
        }

        @Test
        void anotherClientErrorMeansUnavailable() {
            server.expect(requestTo(releaseUrl)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem(409, "INVALID_RESERVATION_STATE")));

            assertThatThrownBy(() -> client.releaseStock(orderId))
                    .isInstanceOf(StoreServiceUnavailableException.class)
                    .hasMessageContaining(orderId.toString());
        }

        @Test
        void aServerErrorMeansUnavailable() {
            server.expect(requestTo(releaseUrl)).andRespond(withServerError());

            assertThatThrownBy(() -> client.releaseStock(orderId)).isInstanceOf(StoreServiceUnavailableException.class);
        }

        @Test
        void aNetworkErrorDuringReleaseMeansUnavailable() {
            server.expect(requestTo(releaseUrl)).andRespond(request -> {
                throw new IOException("Connection refused");
            });

            assertThatThrownBy(() -> client.releaseStock(orderId)).isInstanceOf(StoreServiceUnavailableException.class);
            server.verify();
        }
    }
}
