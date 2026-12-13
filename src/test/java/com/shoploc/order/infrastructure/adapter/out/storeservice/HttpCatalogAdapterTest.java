package com.shoploc.order.infrastructure.adapter.out.storeservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Store;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpCatalogAdapterTest {

    private static final String BASE = "http://store-service";
    private static final UUID STORE_ID = UUID.randomUUID();

    private MockRestServiceServer server;
    private HttpCatalogAdapter adapter;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new HttpCatalogAdapter(builder.build());
    }

    private static String productsUrl(int page) {
        return BASE + "/api/products?storeId=" + STORE_ID + "&page=" + page + "&size=" + HttpCatalogAdapter.PAGE_SIZE;
    }

    private static String product(UUID id, String type) {
        return """
                {"id":"%s","storeId":"%s","storeName":"Bakery","name":"Bread","description":null,
                 "priceCents":250,"type":"%s","inStock":true,"images":[]}""".formatted(id, STORE_ID, type);
    }

    private static String page(List<String> products) {
        return "{\"content\":[" + String.join(",", products) + "],\"last\":true,\"totalElements\":" + products.size() + "}";
    }

    @Test
    void readsAnActiveStoreAndIgnoresUnknownFields() {
        server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"id":"%s","name":"Bakery","description":"Fresh bread","address":"1 rue de Lille",
                         "latitude":50.6,"longitude":3.0,"pickupExpiryDelayMin":30}""".formatted(STORE_ID),
                        MediaType.APPLICATION_JSON));

        assertThat(adapter.findActiveStore(STORE_ID)).contains(new Store(STORE_ID, "Bakery"));
        server.verify();
    }

    @Test
    void anUnknownOrDisabledStoreIsEmpty() {
        server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withResourceNotFound());

        assertThat(adapter.findActiveStore(STORE_ID)).isEmpty();
    }

    @Test
    void aServerErrorOnTheStoreMeansUnavailable() {
        server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withServerError());

        assertThatThrownBy(() -> adapter.findActiveStore(STORE_ID))
                .isInstanceOf(StoreServiceUnavailableException.class);
    }

    @Test
    void anEmptyStoreAnswerMeansUnavailable() {
        server.expect(requestTo(BASE + "/api/stores/" + STORE_ID)).andRespond(withSuccess());

        assertThatThrownBy(() -> adapter.findActiveStore(STORE_ID))
                .isInstanceOf(StoreServiceUnavailableException.class);
    }

    @Test
    void mapsProductsAndServices() {
        UUID breadId = UUID.randomUUID();
        UUID wrappingId = UUID.randomUUID();
        server.expect(requestTo(productsUrl(0)))
                .andRespond(withSuccess(page(List.of(product(breadId, "PRODUCT"), product(wrappingId, "SERVICE"))),
                        MediaType.APPLICATION_JSON));

        List<Article> articles = adapter.findPublishedArticles(STORE_ID);

        assertThat(articles).containsExactly(
                new Article(breadId, "Bread", 250, true, true),
                new Article(wrappingId, "Bread", 250, false, true));
    }

    @Test
    void aProductWithoutStockIsReadAsOutOfStock() {
        UUID id = UUID.randomUUID();
        server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(
                page(List.of(product(id, "PRODUCT").replace("\"inStock\":true", "\"inStock\":false"))),
                MediaType.APPLICATION_JSON));

        assertThat(adapter.findPublishedArticles(STORE_ID)).containsExactly(new Article(id, "Bread", 250, true, false));
    }

    @Test
    void readsTheNextPageWhileThePageIsFull() {
        List<String> fullPage = IntStream.range(0, HttpCatalogAdapter.PAGE_SIZE)
                .mapToObj(i -> product(UUID.randomUUID(), "PRODUCT")).collect(Collectors.toList());
        server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(page(fullPage), MediaType.APPLICATION_JSON));
        server.expect(requestTo(productsUrl(1)))
                .andRespond(withSuccess(page(List.of(product(UUID.randomUUID(), "PRODUCT"))), MediaType.APPLICATION_JSON));

        assertThat(adapter.findPublishedArticles(STORE_ID)).hasSize(HttpCatalogAdapter.PAGE_SIZE + 1);
        server.verify();
    }

    @Test
    void aMissingPriceIsReadAsZeroAndAnEmptyBodyAsNoArticle() {
        UUID id = UUID.randomUUID();
        server.expect(requestTo(productsUrl(0))).andRespond(withSuccess(
                "{\"content\":[{\"id\":\"" + id + "\",\"name\":\"Free sample\",\"type\":\"PRODUCT\"}]}",
                MediaType.APPLICATION_JSON));

        assertThat(adapter.findPublishedArticles(STORE_ID)).containsExactly(new Article(id, "Free sample", 0, true, false));

        server.reset();
        server.expect(requestTo(productsUrl(0))).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThat(adapter.findPublishedArticles(STORE_ID)).isEmpty();
    }

    @Test
    void aServerErrorOnTheProductsMeansUnavailable() {
        server.expect(requestTo(productsUrl(0))).andRespond(withServerError());

        assertThatThrownBy(() -> adapter.findPublishedArticles(STORE_ID))
                .isInstanceOf(StoreServiceUnavailableException.class)
                .hasMessageContaining(STORE_ID.toString());
    }
}
