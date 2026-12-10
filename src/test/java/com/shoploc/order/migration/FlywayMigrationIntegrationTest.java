package com.shoploc.order.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class FlywayMigrationIntegrationTest {

    private static final AtomicInteger PICKUP_SEQ = new AtomicInteger();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanupDatabase() {
        // Clean tables in reverse dependency order to avoid FK violations
        jdbcTemplate.execute("TRUNCATE TABLE order_status_history CASCADE");
        jdbcTemplate.execute("TRUNCATE TABLE order_line CASCADE");
        jdbcTemplate.execute("TRUNCATE TABLE customer_order CASCADE");
        jdbcTemplate.execute("TRUNCATE TABLE order_checkout CASCADE");
        jdbcTemplate.execute("TRUNCATE TABLE cart_item CASCADE");
        jdbcTemplate.execute("TRUNCATE TABLE cart CASCADE");
    }

    @Test
    void testAllTablesCreated() {
        List<Map<String, Object>> tables = jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name"
        );

        List<String> tableNames = tables.stream()
            .map(m -> (String) m.get("table_name"))
            .toList();

        assertThat(tableNames)
            .contains("cart", "cart_item", "order_checkout", "customer_order", "order_line", "order_status_history");
    }

    @Test
    void testStatusConstraint() {
        setupCheckout();

        // Invalid order status rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, " +
                "(SELECT id FROM order_checkout LIMIT 1), " +
                "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
                "'INVALID', 'ABC123', NOW(), NOW() + INTERVAL '1 hour', 5000, 'ON_SITE', 'TO_PAY')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Valid statuses accepted
        for (String status : new String[]{"CONFIRMED", "PREPARING", "READY", "COLLECTED", "CANCELLED", "EXPIRED"}) {
            insertOrderWithStatus(status);
        }

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(6);
    }

    private void insertOrderWithStatus(String status) {
        String checkoutId = jdbcTemplate.queryForObject(
            "SELECT id::text FROM order_checkout LIMIT 1", String.class
        );
        String orderId = UUID.randomUUID().toString();
        int pickupCodeNum = PICKUP_SEQ.incrementAndGet() % 1000;
        String pickupCode = String.format("ABC%03d", pickupCodeNum);
        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('" + orderId + "'::uuid, '" + checkoutId + "'::uuid, " +
            "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
            "'" + status + "', '" + pickupCode + "', NOW(), NOW() + INTERVAL '1 hour', 5000, 'ON_SITE', 'TO_PAY')"
        );
    }

    @Test
    void testPaymentConstraints() {
        setupCheckout();

        // Test invalid payment_mode
        assertThatThrownBy(() ->
            insertOrderWithPayment("CONFIRMED", "INVALID_MODE", "TO_PAY")
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Test valid payment_modes
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");
        insertOrderWithPayment("CONFIRMED", "ONLINE", "TO_PAY");
        insertOrderWithPayment("CONFIRMED", "WALLET", "TO_PAY");

        // Test invalid payment_status
        assertThatThrownBy(() ->
            insertOrderWithPayment("CONFIRMED", "ON_SITE", "INVALID_STATUS")
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Test valid payment_statuses
        for (String status : new String[]{"TO_PAY", "IN_PROGRESS", "PAID", "FAILED", "REFUND_DUE", "REFUNDED"}) {
            insertOrderWithPayment("CONFIRMED", "ON_SITE", status);
        }
    }

    @Test
    void testPickupSlotConstraint() {
        setupCheckout();

        // End before start rejected
        assertThatThrownBy(() -> {
            String checkoutId = jdbcTemplate.queryForObject("SELECT id::text FROM order_checkout LIMIT 1", String.class);
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + checkoutId + "'::uuid, " +
                "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
                "'CONFIRMED', 'ABC123', NOW() + INTERVAL '1 hour', NOW(), 5000, 'ON_SITE', 'TO_PAY')"
            );
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testPickupDelayMinConstraint() {
        setupCheckout();

        // Zero or negative delay rejected
        assertThatThrownBy(() -> {
            String checkoutId = jdbcTemplate.queryForObject("SELECT id::text FROM order_checkout LIMIT 1", String.class);
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, pickup_delay_min, total_amount, payment_mode, payment_status) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + checkoutId + "'::uuid, " +
                "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
                "'CONFIRMED', 'ABC123', NOW(), NOW() + INTERVAL '30 minutes', 0, 5000, 'ON_SITE', 'TO_PAY')"
            );
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testNegativeAmountRejected() {
        // Negative total_amount rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, 'hash', -100)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testLineItemConstraints() {
        setupCheckout();
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");

        String orderId = jdbcTemplate.queryForObject("SELECT id::text FROM customer_order LIMIT 1", String.class);

        // Quantity > 0 enforced
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + orderId + "'::uuid, " +
                "'301e8400-e29b-41d4-a716-446655440001'::uuid, 'Item', 1000, 0, 0)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // line_total = unit_price * quantity enforced
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + orderId + "'::uuid, " +
                "'301e8400-e29b-41d4-a716-446655440001'::uuid, 'Item', 1000, 2, 1500)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Correct line_total accepted
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + orderId + "'::uuid, " +
            "'301e8400-e29b-41d4-a716-446655440001'::uuid, 'Item', 1000, 2, 2000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_line", Integer.class))
            .isEqualTo(1);
    }

    @Test
    void testCartItemUniqueness() {
        // Same article twice rejected
        UUID cartId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('" + cartId + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid)");

        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + cartId + "'::uuid, " +
            "'860e8400-e29b-41d4-a716-446655440003'::uuid, '301e8400-e29b-41d4-a716-446655440001'::uuid, 1)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + cartId + "'::uuid, " +
                "'860e8400-e29b-41d4-a716-446655440003'::uuid, '301e8400-e29b-41d4-a716-446655440001'::uuid, 1)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testCartCascadeDelete() {
        // Delete cart should delete items
        UUID cartId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('" + cartId + "'::uuid, '660e8400-e29b-41d4-a716-446655440002'::uuid)");
        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + cartId + "'::uuid, " +
            "'860e8400-e29b-41d4-a716-446655440003'::uuid, '302e8400-e29b-41d4-a716-446655440002'::uuid, 1)"
        );

        jdbcTemplate.update("DELETE FROM cart WHERE id = '" + cartId + "'::uuid");

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cart_item", Integer.class))
            .isEqualTo(0);
    }

    @Test
    void testOrderNoCascadeDelete() {
        setupCheckout();
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");
        String orderId = jdbcTemplate.queryForObject("SELECT id::text FROM customer_order LIMIT 1", String.class);

        // Add order line
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + orderId + "'::uuid, " +
            "'303e8400-e29b-41d4-a716-446655440003'::uuid, 'Item', 1000, 1, 1000)"
        );

        // Delete order should fail
        assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM customer_order WHERE id = '" + orderId + "'::uuid")
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testIdempotencyKeyUniqueness() {
        // Same (customer_id, idempotency_key) rejected
        UUID idempotencyKey = UUID.randomUUID();
        String id1 = UUID.randomUUID().toString();
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
            "VALUES ('" + id1 + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, " +
            "'" + idempotencyKey + "'::uuid, 'hash1', 5000)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, " +
                "'" + idempotencyKey + "'::uuid, 'hash2', 6000)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Multiple NULLs accepted
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, 'hash3', 7000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_checkout", Integer.class))
            .isGreaterThanOrEqualTo(2);
    }

    @Test
    void testPickupCodePartialUniqueness() {
        // Pickup code is unique only for active statuses (CONFIRMED, PREPARING, READY)
        setupCheckout();
        String storeId = "860e8400-e29b-41d4-a716-446655440003";
        String pickupCode = "REUSE1";

        // Insert first order in CONFIRMED state
        String firstOrderId = insertOrderWithCustomPickupCode("CONFIRMED", storeId, pickupCode);

        // Cannot insert second order with same code while first is CONFIRMED
        assertThatThrownBy(() ->
            insertOrderWithCustomPickupCode("CONFIRMED", storeId, pickupCode)
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Move first order to terminal state (COLLECTED)
        jdbcTemplate.update("UPDATE customer_order SET status = 'COLLECTED' WHERE id = '" + firstOrderId + "'::uuid");

        // Now CAN insert new order with same code (old one is terminal)
        String secondOrderId = insertOrderWithCustomPickupCode("CONFIRMED", storeId, pickupCode);

        // Can insert same code in different store
        String otherStoreId = "970e8400-e29b-41d4-a716-446655440004";
        String thirdOrderId = insertOrderWithCustomPickupCode("CONFIRMED", otherStoreId, pickupCode);

        // Verify all three orders exist
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(3);
    }

    @Test
    void testSingleCartPerCustomer() {
        // One cart per customer enforced
        UUID customerId = UUID.randomUUID();
        UUID cartId1 = UUID.randomUUID();
        UUID cartId2 = UUID.randomUUID();

        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('" + cartId1 + "'::uuid, '" + customerId + "'::uuid)");

        // Cannot insert second cart for same customer
        assertThatThrownBy(() ->
            jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('" + cartId2 + "'::uuid, '" + customerId + "'::uuid)")
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testCartItemQuantityMustBePositive() {
        // Quantity 0 rejected
        UUID cartId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('" + cartId + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid)");

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + cartId + "'::uuid, " +
                "'860e8400-e29b-41d4-a716-446655440003'::uuid, '301e8400-e29b-41d4-a716-446655440001'::uuid, 0)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Negative quantity rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + cartId + "'::uuid, " +
                "'860e8400-e29b-41d4-a716-446655440003'::uuid, '301e8400-e29b-41d4-a716-446655440001'::uuid, -1)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testOrderWithHistoryCannotBeDeleted() {
        // Order with status history entries cannot be deleted (no cascade)
        setupCheckout();
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");
        String orderId = jdbcTemplate.queryForObject("SELECT id::text FROM customer_order LIMIT 1", String.class);

        // Add status history entry
        jdbcTemplate.update(
            "INSERT INTO order_status_history (id, order_id, from_status, to_status, actor_id, actor_role, changed_at) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + orderId + "'::uuid, " +
            "NULL, 'CONFIRMED', '660e8400-e29b-41d4-a716-446655440001'::uuid, 'CUSTOMER', NOW())"
        );

        // Delete order should fail (no cascade delete on status_history)
        assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM customer_order WHERE id = '" + orderId + "'::uuid")
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testOldFrenchEnumValuesRejected() {
        // Old French values must be rejected (migration should use English only)
        setupCheckout();

        // Old status values in French (CONFIRMEE, PREP, PRETE, RETIREE, ANNULEE, EXPIREE)
        assertThatThrownBy(() ->
            insertOrderWithCustomPickupCode("CONFIRMEE", "860e8400-e29b-41d4-a716-446655440003", "OLD1")
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Old payment_mode in French (SUR_PLACE, EN_LIGNE, PORTEFEUILLE)
        assertThatThrownBy(() -> {
            setupCheckout();
            String checkoutId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM order_checkout LIMIT 1", String.class
            );
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + checkoutId + "'::uuid, " +
                "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
                "'CONFIRMED', 'TST1', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'SUR_PLACE', 'TO_PAY')"
            );
        }).isInstanceOf(DataIntegrityViolationException.class);

        // Old payment_status in French (A_PAYER, EN_COURS, PAYE, REMBOURSER, REMBOURSE)
        assertThatThrownBy(() -> {
            setupCheckout();
            String checkoutId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM order_checkout LIMIT 1", String.class
            );
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + checkoutId + "'::uuid, " +
                "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
                "'CONFIRMED', 'TST2', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'ON_SITE', 'A_PAYER')"
            );
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testNoForeignKeysToOtherServices() {
        // Verify that order-service has NO foreign keys to user-service, store-service, etc.
        // All external service references use UUID without constraints
        setupCheckout();

        // Can insert order with non-existent customer_id (UUID)
        String checkoutId = jdbcTemplate.queryForObject(
            "SELECT id::text FROM order_checkout LIMIT 1", String.class
        );
        String fakeCustomerId = UUID.randomUUID().toString();
        String fakeStoreId = UUID.randomUUID().toString();

        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('" + UUID.randomUUID() + "'::uuid, '" + checkoutId + "'::uuid, " +
            "'" + fakeCustomerId + "'::uuid, 'Unknown', '" + fakeStoreId + "'::uuid, 'Unknown Store', " +
            "'CONFIRMED', 'FK01', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'ON_SITE', 'TO_PAY')"
        );

        // If FK constraint existed, this would fail - but it shouldn't
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isGreaterThanOrEqualTo(1);
    }

    private void setupCheckout() {
        String checkoutId = UUID.randomUUID().toString();
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('" + checkoutId + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, 'hash123', 5000)"
        );
    }

    private String insertOrderWithCustomPickupCode(String status, String storeId, String pickupCode) {
        String checkoutId = jdbcTemplate.queryForObject(
            "SELECT id::text FROM order_checkout LIMIT 1", String.class
        );
        String orderId = UUID.randomUUID().toString();
        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('" + orderId + "'::uuid, '" + checkoutId + "'::uuid, " +
            "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '" + storeId + "'::uuid, 'Store', " +
            "'" + status + "', '" + pickupCode + "', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'ON_SITE', 'TO_PAY')"
        );
        return orderId;
    }

    private void insertOrderWithPayment(String status, String paymentMode, String paymentStatus) {
        String checkoutId = jdbcTemplate.queryForObject(
            "SELECT id::text FROM order_checkout LIMIT 1", String.class
        );
        String orderId = UUID.randomUUID().toString();
        int pickupCodeNum = PICKUP_SEQ.incrementAndGet() % 1000;
        String pickupCode = String.format("ABC%03d", pickupCodeNum);
        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('" + orderId + "'::uuid, '" + checkoutId + "'::uuid, " +
            "'660e8400-e29b-41d4-a716-446655440001'::uuid, 'Customer', '860e8400-e29b-41d4-a716-446655440003'::uuid, 'Store', " +
            "'" + status + "', '" + pickupCode + "', NOW(), NOW() + INTERVAL '30 minutes', 5000, '" + paymentMode + "', '" + paymentStatus + "')"
        );
    }
}
