package com.shoploc.order.migration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FlywayMigrationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void testAllTablesCreated() {
        // Verify all 6 tables exist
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
    void testCartTableStructure() {
        List<Map<String, Object>> columns = jdbcTemplate.queryForList(
            "SELECT column_name, data_type, is_nullable FROM information_schema.columns " +
            "WHERE table_name = 'cart' ORDER BY ordinal_position"
        );

        assertThat(columns).isNotEmpty().hasSize(4);
        List<String> columnNames = columns.stream()
            .map(m -> (String) m.get("column_name"))
            .toList();
        assertThat(columnNames).contains("id", "customer_id", "created_at", "updated_at");
    }

    @Test
    void testOrderStatusConstraint() {
        setupCheckout();

        // Invalid status rejected
        assertThatThrownBy(() -> insertOrder("INVALID_STATUS", "ON_SITE", "TO_PAY"))
            .isInstanceOf(DataIntegrityViolationException.class);

        // Valid statuses accepted
        for (String status : new String[]{"CONFIRMED", "PREPARING", "READY", "COLLECTED", "CANCELLED", "EXPIRED"}) {
            insertOrder(status, "ON_SITE", "TO_PAY");
        }

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(6);
    }

    @Test
    void testPaymentModeConstraint() {
        setupCheckout();

        // Invalid payment_mode rejected
        assertThatThrownBy(() -> insertOrder("CONFIRMED", "INVALID_MODE", "TO_PAY"))
            .isInstanceOf(DataIntegrityViolationException.class);

        // Valid modes accepted
        for (String mode : new String[]{"ON_SITE", "ONLINE", "WALLET"}) {
            insertOrder("CONFIRMED", mode, "TO_PAY");
        }

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(3);
    }

    @Test
    void testPaymentStatusConstraint() {
        setupCheckout();

        // Invalid payment_status rejected
        assertThatThrownBy(() -> insertOrder("CONFIRMED", "ON_SITE", "INVALID_PAYMENT_STATUS"))
            .isInstanceOf(DataIntegrityViolationException.class);

        // Valid statuses accepted
        for (String status : new String[]{"TO_PAY", "IN_PROGRESS", "PAID", "FAILED", "REFUND_DUE", "REFUNDED"}) {
            insertOrder("CONFIRMED", "ON_SITE", status);
        }

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(6);
    }

    @Test
    void testPickupSlotConstraint() {
        setupCheckout();

        // End before start rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('101e8400-e29b-41d4-a716-446655440001', '550e8400-e29b-41d4-a716-446655440000', " +
                "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
                "'CONFIRMED', 'ABC123', NOW() + INTERVAL '1 hour', NOW(), 5000, 'ON_SITE', 'TO_PAY')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testPickupDelayMinConstraint() {
        setupCheckout();

        // Zero or negative delay rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, pickup_delay_min, total_amount, payment_mode, payment_status) " +
                "VALUES ('101e8400-e29b-41d4-a716-446655440001', '550e8400-e29b-41d4-a716-446655440000', " +
                "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
                "'CONFIRMED', 'ABC123', NOW(), NOW() + INTERVAL '30 minutes', 0, 5000, 'ON_SITE', 'TO_PAY')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Positive delay accepted
        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, pickup_delay_min, total_amount, payment_mode, payment_status) " +
            "VALUES ('101e8400-e29b-41d4-a716-446655440001', '550e8400-e29b-41d4-a716-446655440000', " +
            "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
            "'CONFIRMED', 'ABC123', NOW(), NOW() + INTERVAL '30 minutes', 15, 5000, 'ON_SITE', 'TO_PAY')"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(1);
    }

    @Test
    void testNegativeAmountRejected() {
        // Negative total_amount in checkout rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
                "VALUES ('550e8400-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', 'hash', -100)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testOrderLineQuantityConstraint() {
        setupCheckout();
        insertOrder("CONFIRMED", "ON_SITE", "TO_PAY");

        // Zero or negative quantity rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('201e8400-e29b-41d4-a716-446655440001', " +
                "(SELECT id FROM customer_order LIMIT 1), " +
                "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 0, 0)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testOrderLineLineTotalConstraint() {
        setupCheckout();
        insertOrder("CONFIRMED", "ON_SITE", "TO_PAY");

        // line_total != unit_price * quantity rejected
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
                "VALUES ('201e8400-e29b-41d4-a716-446655440001', " +
                "(SELECT id FROM customer_order LIMIT 1), " +
                "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 2, 1500)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Correct calculation accepted
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('201e8400-e29b-41d4-a716-446655440001', " +
            "(SELECT id FROM customer_order LIMIT 1), " +
            "'301e8400-e29b-41d4-a716-446655440001', 'Item', 1000, 2, 2000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_line", Integer.class))
            .isEqualTo(1);
    }

    @Test
    void testPickupCodePartialUniqueness() {
        setupCheckout();

        // Same code in CONFIRMED status rejected
        insertOrder("CONFIRMED", "ON_SITE", "TO_PAY");
        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
                "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
                "VALUES ('102e8400-e29b-41d4-a716-446655440002', '550e8400-e29b-41d4-a716-446655440000', " +
                "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
                "'CONFIRMED', 'ABC123', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'ON_SITE', 'TO_PAY')"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Same code reusable after COLLECTED
        jdbcTemplate.update(
            "UPDATE customer_order SET status = 'COLLECTED' WHERE status = 'CONFIRMED'"
        );

        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('102e8400-e29b-41d4-a716-446655440002', '550e8400-e29b-41d4-a716-446655440000', " +
            "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
            "'CONFIRMED', 'ABC123', NOW(), NOW() + INTERVAL '30 minutes', 5000, 'ON_SITE', 'TO_PAY')"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class))
            .isEqualTo(2);
    }

    @Test
    void testCartItemUnicityConstraint() {
        // Same article twice rejected
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('401e8400-e29b-41d4-a716-446655440001', '660e8400-e29b-41d4-a716-446655440001')");

        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('501e8400-e29b-41d4-a716-446655440001', '401e8400-e29b-41d4-a716-446655440001', " +
            "'860e8400-e29b-41d4-a716-446655440003', '301e8400-e29b-41d4-a716-446655440001', 1)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
                "VALUES ('501e8400-e29b-41d4-a716-446655440002', '401e8400-e29b-41d4-a716-446655440001', " +
                "'860e8400-e29b-41d4-a716-446655440003', '301e8400-e29b-41d4-a716-446655440001', 1)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testCartCascadeDelete() {
        // Delete cart should delete items
        jdbcTemplate.update("INSERT INTO cart (id, customer_id) VALUES ('402e8400-e29b-41d4-a716-446655440002', '660e8400-e29b-41d4-a716-446655440002')");
        jdbcTemplate.update(
            "INSERT INTO cart_item (id, cart_id, store_id, article_id, quantity) " +
            "VALUES ('502e8400-e29b-41d4-a716-446655440002', '402e8400-e29b-41d4-a716-446655440002', " +
            "'860e8400-e29b-41d4-a716-446655440003', '302e8400-e29b-41d4-a716-446655440002', 1)"
        );

        jdbcTemplate.update("DELETE FROM cart WHERE id = '402e8400-e29b-41d4-a716-446655440002'");

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cart_item", Integer.class))
            .isEqualTo(0);
    }

    @Test
    void testOrderNoCascadeDelete() {
        setupCheckout();
        insertOrder("CONFIRMED", "ON_SITE", "TO_PAY");
        String orderId = jdbcTemplate.queryForObject("SELECT id FROM customer_order LIMIT 1", String.class);

        // Add order line
        jdbcTemplate.update(
            "INSERT INTO order_line (id, order_id, article_id, label, unit_price, quantity, line_total) " +
            "VALUES ('203e8400-e29b-41d4-a716-446655440003', '" + orderId + "', " +
            "'303e8400-e29b-41d4-a716-446655440003', 'Item', 1000, 1, 1000)"
        );

        // Delete order should fail (has order_line)
        assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM customer_order WHERE id = '" + orderId + "'")
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void testIdempotencyKeyUniqueness() {
        // Same (customer, idempotency_key) rejected
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
            "VALUES ('550e8400-e29b-41d4-a716-446655440000', '660e8400-e29b-41d4-a716-446655440001', " +
            "'aaaa-bbbb-cccc', 'hash1', 5000)"
        );

        assertThatThrownBy(() ->
            jdbcTemplate.update(
                "INSERT INTO order_checkout (id, customer_id, idempotency_key, request_hash, total_amount) " +
                "VALUES ('550e8400-e29b-41d4-a716-446655440001', '660e8400-e29b-41d4-a716-446655440001', " +
                "'aaaa-bbbb-cccc', 'hash2', 6000)"
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        // Multiple NULLs accepted
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('550e8400-e29b-41d4-a716-446655440002', '660e8400-e29b-41d4-a716-446655440001', 'hash3', 7000)"
        );

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_checkout", Integer.class))
            .isEqualTo(2);
    }

    private void setupCheckout() {
        String checkoutId = "550" + (System.nanoTime() % 1000000) + "-e29b-41d4-a716-446655440000";
        jdbcTemplate.update(
            "INSERT INTO order_checkout (id, customer_id, request_hash, total_amount) " +
            "VALUES ('" + checkoutId + "', '660e8400-e29b-41d4-a716-446655440001', 'hash123', 5000)"
        );
    }

    private void insertOrder(String status, String paymentMode, String paymentStatus) {
        String checkoutId = (String) jdbcTemplate.queryForObject(
            "SELECT id FROM order_checkout LIMIT 1", String.class
        );
        String orderId = "60" + (System.nanoTime() % 1000000) + "-e29b-41d4-a716-446655440000";
        jdbcTemplate.update(
            "INSERT INTO customer_order (id, checkout_id, customer_id, customer_display_name, store_id, store_name, " +
            "status, pickup_code, pickup_slot_start, pickup_slot_end, total_amount, payment_mode, payment_status) " +
            "VALUES ('" + orderId + "', '" + checkoutId + "', " +
            "'660e8400-e29b-41d4-a716-446655440001', 'Customer', '860e8400-e29b-41d4-a716-446655440003', 'Store', " +
            "'" + status + "', 'ABC" + (System.nanoTime() % 999) + "', NOW(), NOW() + INTERVAL '30 minutes', 5000, '" + paymentMode + "', '" + paymentStatus + "')"
        );
    }
}
