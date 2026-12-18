package com.shoploc.order.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import com.shoploc.order.config.ShoplocProperties.Jwt;
import com.shoploc.order.config.ShoplocProperties.Orders;
import com.shoploc.order.config.ShoplocProperties.StoreService;
import org.junit.jupiter.api.Test;

class ShoplocPropertiesTest {

    private static final Jwt JWT = new Jwt("test-secret-for-unit-tests-only-0123456789");
    private static final Orders ORDERS = new Orders(30);
    private static final String KEY = "test-internal-key-for-unit-tests-only-0123";
    private static final StoreService STORE = new StoreService("http://store-service", Duration.ofSeconds(2), KEY);

    @Test
    void acceptsCompleteSettings() {
        assertThatCode(() -> new ShoplocProperties("lille", JWT, ORDERS, STORE)).doesNotThrowAnyException();
    }

    @Test
    void refusesAMissingCity() {
        assertThatThrownBy(() -> new ShoplocProperties(" ", JWT, ORDERS, STORE))
                .hasMessageContaining("CITY");
        assertThatThrownBy(() -> new ShoplocProperties(null, JWT, ORDERS, STORE))
                .hasMessageContaining("CITY");
    }

    @Test
    void refusesAMissingOrShortSecret() {
        Jwt shortSecret = new Jwt("too-short");
        Jwt noSecret = new Jwt(null);

        assertThatThrownBy(() -> new ShoplocProperties("lille", shortSecret, ORDERS, STORE))
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new ShoplocProperties("lille", noSecret, ORDERS, STORE))
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new ShoplocProperties("lille", null, ORDERS, STORE))
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void refusesInvalidOrderSettings() {
        Orders negative = new Orders(-1);

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, negative, STORE))
                .hasMessageContaining("min-lead-minutes");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, null, STORE))
                .hasMessageContaining("min-lead-minutes");
    }

    @Test
    void refusesAnIncompleteStoreServiceSetting() {
        StoreService noUrl = new StoreService("", Duration.ofSeconds(2), KEY);
        StoreService nullUrl = new StoreService(null, Duration.ofSeconds(2), KEY);
        StoreService noTimeout = new StoreService("http://store-service", null, KEY);

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, noUrl))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, nullUrl))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, noTimeout))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, null))
                .hasMessageContaining("STORE_SERVICE_URL");
    }

    @Test
    void refusesAMissingOrShortInternalApiKey() {
        StoreService noKey = new StoreService("http://store-service", Duration.ofSeconds(2), null);
        StoreService shortKey = new StoreService("http://store-service", Duration.ofSeconds(2), "too-short");

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, noKey))
                .hasMessageContaining("INTERNAL_API_KEY");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, shortKey))
                .hasMessageContaining("INTERNAL_API_KEY");
    }
}
