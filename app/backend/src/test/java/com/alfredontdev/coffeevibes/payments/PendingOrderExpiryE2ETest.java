package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.service.PendingOrderExpiry;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PendingOrderExpiryE2ETest {

    @Autowired PendingOrderExpiry expiry;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private int userId;
    private int categoryId;
    private int productId;

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-expiry@x.com') returning \"id\"",
                Integer.class);
        categoryId = jdbc.queryForObject("insert into \"Category\" (\"name\", \"slug\") "
                + "values ('Expiry', 'expiry') returning \"id\"", Integer.class);
        productId = jdbc.queryForObject("insert into \"Product\" (\"name\", \"categoryId\", \"productType\", "
                + "\"basePrice\", \"stock\") values ('Muffin', ?, 'bebida', 4.50, 3) returning \"id\"",
                Integer.class, categoryId);
    }

    @AfterEach
    void cleanUp() {
        String mine = "select \"id\" from \"Order\" where \"userId\" = ?";
        jdbc.update("delete from \"Payment\" where \"orderId\" in (" + mine + ")", userId);
        jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", userId);
        jdbc.update("delete from \"Order\" where \"userId\" = ?", userId);
        jdbc.update("delete from \"Product\" where \"id\" = ?", productId);
        jdbc.update("delete from \"Category\" where \"id\" = ?", categoryId);
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private int orderAged(int minutes) {
        int id = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\", "
                + "\"createdAt\") values (?, 'LOCAL', 9.00, 9.00, now() - make_interval(mins => ?)) returning \"id\"",
                Integer.class, userId, minutes);
        jdbc.update("insert into \"OrderItem\" (\"orderId\", \"productId\", \"productName\", \"quantity\", "
                + "\"unitPrice\", \"totalPrice\") values (?, ?, 'Muffin', 2, 4.50, 9.00)", id, productId);
        return id;
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    @Test
    void cancelsOnlyOldOrdersAndReturnsTheirStockOnce() {
        int old = orderAged(120);
        int recent = orderAged(70);

        expiry.run();
        expiry.run();

        assertThat(orderStatus(old)).isEqualTo("CANCELLED");
        assertThat(orderStatus(recent)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select \"stock\" from \"Product\" where \"id\" = ?", Integer.class,
                productId)).isEqualTo(5);
    }

    @Test
    void anOldChargeWithTheSameReferenceNeitherPaysNorHoldsTheOrder() {
        int id = orderAged(120);
        jdbc.update("insert into \"Payment\" (\"orderId\", \"mpPreferenceId\", \"amount\") values (?, 'pref', 9.00)", id);
        when(gateway.searchPayments(id)).thenReturn(List.of(new GatewayPayment("old-1", id, "approved",
                new BigDecimal("9.00"), "PEN", Instant.now().minus(Duration.ofDays(30)))));

        expiry.run();

        assertThat(orderStatus(id)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ? "
                + "and \"mpPaymentId\" is not null", Integer.class, id)).isZero();
    }
}
