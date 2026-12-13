package com.shoploc.order.infrastructure.adapter.out.storeservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.UUID;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class StoreServiceClientConfigTest {

    private static final ShoplocProperties.StoreService STORE_SERVICE = new ShoplocProperties.StoreService(
            "http://store-service", Duration.ofSeconds(2), "test-internal-key-for-unit-tests-only-0123");

    /**
     * Review of PR #8: store-service reads any token sent to GET /api/stores/{id} as a user and expects a
     * UUID subject, so a service token made every order fail with 503. The public calls carry no token.
     */
    @Test
    void theCallsToTheCatalogCarryNoToken() {
        RestClient.Builder builder = StoreServiceClientConfig.builder(STORE_SERVICE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UUID storeId = UUID.randomUUID();
        server.expect(requestTo("http://store-service/api/stores/" + storeId))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess("{\"id\":\"" + storeId + "\",\"name\":\"Bakery\"}", MediaType.APPLICATION_JSON));

        new HttpCatalogAdapter(builder.build()).findActiveStore(storeId);

        server.verify();
    }

    @Test
    void theBeanUsesTheConfiguredStoreService() {
        ShoplocProperties properties = new ShoplocProperties("lille",
                new ShoplocProperties.Jwt("test-secret-for-unit-tests-only-0123456789"),
                new ShoplocProperties.Orders(30), new ShoplocProperties.Payments(false), STORE_SERVICE);

        assertThat(new StoreServiceClientConfig().storeServiceRestClient(properties)).isNotNull();
    }
}
