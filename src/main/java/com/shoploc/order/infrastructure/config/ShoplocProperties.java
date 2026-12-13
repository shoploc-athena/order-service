package com.shoploc.order.infrastructure.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings read from application.properties (shoploc.*), themselves filled from environment variables.
 * The service refuses to start if a required value is missing, instead of failing later on a request.
 */
@ConfigurationProperties(prefix = "shoploc")
public record ShoplocProperties(String city, Jwt jwt, Orders orders, Payments payments, StoreService storeService) {

    private static final int MIN_SECRET_BYTES = 32;

    /** Secret shared with user-service (signs user tokens) and store-service (checks the order-service token). */
    public record Jwt(String secret) {
    }

    /** @param minLeadMinutes shortest delay, in minutes, between now and the start of a pickup slot */
    public record Orders(int minLeadMinutes) {
    }

    /** @param onlineEnabled ONLINE payment is refused (422) while this is false */
    public record Payments(boolean onlineEnabled) {
    }

    /**
     * @param url            base URL of the store-service of the same city (no default: in a container,
     *                       localhost would be order-service itself)
     * @param timeout        connection and read timeout
     * @param internalApiKey key sent in X-Internal-Api-Key to /internal/** of store-service (stock reservations)
     */
    public record StoreService(String url, Duration timeout, String internalApiKey) {
    }

    public ShoplocProperties {
        if (city == null || city.isBlank()) {
            throw new IllegalStateException("CITY must be set");
        }
        if (jwt == null || isTooShort(jwt.secret())) {
            throw new IllegalStateException("JWT_SECRET must be set and contain at least 32 bytes");
        }
        if (orders == null || orders.minLeadMinutes() < 0) {
            throw new IllegalStateException("shoploc.orders.min-lead-minutes must be zero or positive");
        }
        if (payments == null) {
            throw new IllegalStateException("shoploc.payments.online-enabled must be set");
        }
        if (storeService == null || storeService.url() == null || storeService.url().isBlank()
                || storeService.timeout() == null) {
            throw new IllegalStateException("STORE_SERVICE_URL and shoploc.store-service.timeout must be set");
        }
        if (isTooShort(storeService.internalApiKey())) {
            throw new IllegalStateException("INTERNAL_API_KEY must be set and contain at least 32 bytes");
        }
    }

    /** Secrets are measured in bytes, as the HMAC key (JWT) and store-service (internal key) do. */
    private static boolean isTooShort(String secret) {
        return secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES;
    }
}
