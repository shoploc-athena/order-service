package com.shoploc.order.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FlywayMigrationIntegrationTest {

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
        int pickupCodeNum = (int) (System.nanoTime() % 999999);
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
            String checkoutId = jdbcTemplate.queryForObject("SELECT id FROM order_checkout LIMIT 1", String.class);
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('20" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + checkoutId + "', " +
                "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
                "'CONFIRMED', 'ABC123', NOW() + INTERVAL '1 hour', NOW(), 5000, 'ON_SITE', 'TO_PAY')"
            );
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testPickupDelayMinConstraint() {
        setupCheckout();

        // Zero or negative delay rejected
        assertThatThrownBy(() -> {
            String checkoutId = jdbcTemplate.queryForObject("SELECT id FROM order_checkout LIMIT 1", String.class);
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, pickup_delay_min, total_amount, payment_mode, payment_status) " +
                "VALUES ('30" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + checkoutId + "', " +
                "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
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
                "VALUES ('40" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', 'hash', -100)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testLineItemConstraints() {
        setupCheckout();
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");

        String orderId = jdbcTemplate.queryForObject("SELECT id FROM customer_order LIMIT 1", String.class);

        // Quantity > 0 enforced
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('50" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + orderId + "', " +
                "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 0, 0)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // line_total = unit_price * quantity enforced
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('50" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + orderId + "', " +
                "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 2, 1500)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Correct line_total accepted
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('50" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + orderId + "', " +
            "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 2, 2000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_line", Integer.class))
            .isEqualTo(1);
    }

    @Test
    void testCartItemUniqueness() {
        // Same article twice rejected
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('601e8400-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001')");

        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('701e8400-e29b-41d4-a716-446655440000', '601e8400-e29b-41d4-a716-446655440000', " +
            "'860e8400-e29b-41d4-a716-446655440003', '301e8400-e29b-41d4-a716-446655440001', 1)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
                "VALUES ('70" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '601e8400-e29b-41d4-a716-446655440000', " +
                "'860e8400-e29b-41d4-a716-446655440003', '301e8400-e29b-41d4-a716-446655440001', 1)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testCartCascadeDelete() {
        // Delete cart should delete items
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('602e8400-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440002')");
        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('702e8400-e29b-41d4-a716-446655440000', '602e8400-e29b-41d4-a716-446655440000', " +
            "'860e8400-e29b-41d4-a716-446655440003', '302e8400-e29b-41d4-a716-446655440002', 1)"
        );

        jdbcTemplate.update("DELETE FROM cart WHERE id = '602e8400-e29b-41d4-a716-446655440000'");

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cart_item", Integer.class))
            .isEqualTo(0);
    }

    @Test
    void testOrderNoCascadeDelete() {
        setupCheckout();
        insertOrderWithPayment("CONFIRMED", "ON_SITE", "TO_PAY");
        String orderId = jdbcTemplate.queryForObject("SELECT id FROM customer_order LIMIT 1", String.class);

        // Add order line
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('80" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '" + orderId + "', " +
            "'303e8400-e29b-41d4-a716-446655440003', 'Item', 1000, 1, 1000)"
        );

        // Delete order should fail
        assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM customer_order WHERE id = '" + orderId + "'")
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testIdempotencyKeyUniqueness() {
        // Same (customer_id, idempotency_key) rejected
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
            "VALUES ('90" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', " +
            "'aaaa-bbbb-cccc', 'hash1', 5000)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
                "VALUES ('90" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', " +
                "'aaaa-bbbb-cccc', 'hash2', 6000)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Multiple NULLs accepted
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('90" + System.nanoTime() % 100000 + "-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', 'hash3', 7000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_checkout", Integer.class))
            .isGreaterThanOrEqualTo(2);
    }

    private void setupCheckout() {
        String checkoutId = UUID.randomUUID().toString();
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('" + checkoutId + "'::uuid, '660e8400-e29b-41d4-a716-446655440001'::uuid, 'hash123', 5000)"
        );
    }

    private void insertOrderWithPayment(String status, String paymentMode, String paymentStatus) {
        String checkoutId = jdbcTemplate.queryForObject(
            "SELECT id::text FROM order_checkout LIMIT 1", String.class
        );
        String orderId = UUID.randomUUID().toString();
        int pickupCodeNum = (int) (System.nanoTime() % 999999);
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
