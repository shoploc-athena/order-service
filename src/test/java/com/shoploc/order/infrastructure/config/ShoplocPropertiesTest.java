package com.shoploc.order.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import com.shoploc.order.infrastructure.config.ShoplocProperties.Jwt;
import com.shoploc.order.infrastructure.config.ShoplocProperties.Orders;
import com.shoploc.order.infrastructure.config.ShoplocProperties.Payments;
import com.shoploc.order.infrastructure.config.ShoplocProperties.StoreService;
import org.junit.jupiter.api.Test;

class ShoplocPropertiesTest {

    private static final Jwt JWT = new Jwt("test-secret-for-unit-tests-only-0123456789");
    private static final Orders ORDERS = new Orders(30);
    private static final Payments PAYMENTS = new Payments(false);
    private static final String KEY = "test-internal-key-for-unit-tests-only-0123";
    private static final StoreService STORE = new StoreService("http://store-service", Duration.ofSeconds(2), KEY);

    @Test
    void acceptsCompleteSettings() {
        assertThatCode(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, STORE)).doesNotThrowAnyException();
    }

    @Test
    void refusesAMissingCity() {
        assertThatThrownBy(() -> new ShoplocProperties(" ", JWT, ORDERS, PAYMENTS, STORE))
                .hasMessageContaining("CITY");
        assertThatThrownBy(() -> new ShoplocProperties(null, JWT, ORDERS, PAYMENTS, STORE))
                .hasMessageContaining("CITY");
    }

    @Test
    void refusesAMissingOrShortSecret() {
        Jwt shortSecret = new Jwt("too-short");
        Jwt noSecret = new Jwt(null);

        assertThatThrownBy(() -> new ShoplocProperties("lille", shortSecret, ORDERS, PAYMENTS, STORE))
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new ShoplocProperties("lille", noSecret, ORDERS, PAYMENTS, STORE))
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new ShoplocProperties("lille", null, ORDERS, PAYMENTS, STORE))
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void refusesInvalidOrderAndPaymentSettings() {
        Orders negative = new Orders(-1);

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, negative, PAYMENTS, STORE))
                .hasMessageContaining("min-lead-minutes");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, null, PAYMENTS, STORE))
                .hasMessageContaining("min-lead-minutes");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, null, STORE))
                .hasMessageContaining("online-enabled");
    }

    @Test
    void refusesAnIncompleteStoreServiceSetting() {
        StoreService noUrl = new StoreService("", Duration.ofSeconds(2), KEY);
        StoreService nullUrl = new StoreService(null, Duration.ofSeconds(2), KEY);
        StoreService noTimeout = new StoreService("http://store-service", null, KEY);

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, noUrl))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, nullUrl))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, noTimeout))
                .hasMessageContaining("STORE_SERVICE_URL");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, null))
                .hasMessageContaining("STORE_SERVICE_URL");
    }

    @Test
    void refusesAMissingOrShortInternalApiKey() {
        StoreService noKey = new StoreService("http://store-service", Duration.ofSeconds(2), null);
        StoreService shortKey = new StoreService("http://store-service", Duration.ofSeconds(2), "too-short");

        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, noKey))
                .hasMessageContaining("INTERNAL_API_KEY");
        assertThatThrownBy(() -> new ShoplocProperties("lille", JWT, ORDERS, PAYMENTS, shortKey))
                .hasMessageContaining("INTERNAL_API_KEY");
    }
}
