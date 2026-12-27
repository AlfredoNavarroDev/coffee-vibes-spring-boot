package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentWebhookE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private int userId;
    private int orderId;

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-hook@x.com') returning \"id\"",
                Integer.class);
        orderId = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") "
                + "values (?, 'LOCAL', 9.00, 9.00) returning \"id\"", Integer.class, userId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from \"Payment\" where \"orderId\" = ?", orderId);
        jdbc.update("delete from \"Order\" where \"id\" = ?", orderId);
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private static MockHttpServletRequestBuilder notice(String type, String dataId) {
        String manifest = "id:" + dataId + ";request-id:req-1;ts:5;";
        return post("/payments/webhook").queryParam("type", type).queryParam("data.id", dataId)
                .header("x-request-id", "req-1")
                .header("x-signature", "ts=5,v1=" + WebhookSignatureTest.sign(manifest, "test-webhook-secret"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"" + type + "\",\"data\":{\"id\":\"" + dataId + "\"}}");
    }

    private String orderStatus() {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, orderId);
    }

    @Test
    void aRepeatedSignedNoticePaysTheOrderOnce() throws Exception {
        when(gateway.findPayment(501L)).thenReturn(Optional.of(
                new GatewayPayment("501", orderId, "approved", new BigDecimal("9.00"), "PEN", Instant.now())));

        for (int i = 0; i < 3; i++) {
            mvc.perform(notice("payment", "501"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));
        }

        assertThat(orderStatus()).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class,
                orderId)).isEqualTo(1);
    }

    @Test
    void aNoticeAboutAChargeOlderThanTheOrderIsAcknowledgedAndIgnored() throws Exception {
        when(gateway.findPayment(504L)).thenReturn(Optional.of(new GatewayPayment("504", orderId, "approved",
                new BigDecimal("9.00"), "PEN", Instant.now().minus(Duration.ofHours(1)))));

        mvc.perform(notice("payment", "504")).andExpect(status().isOk());

        assertThat(orderStatus()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class,
                orderId)).isZero();
    }

    @Test
    void unsignedOrForgedNoticesAreRejected() throws Exception {
        mvc.perform(post("/payments/webhook").queryParam("type", "payment").queryParam("data.id", "501"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mvc.perform(post("/payments/webhook").queryParam("type", "payment").queryParam("data.id", "501")
                        .header("x-signature", "ts=5,v1=deadbeef"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(gateway);
        assertThat(orderStatus()).isEqualTo("PENDING");
    }

    @Test
    void noticesWeCannotUseAreAcknowledged() throws Exception {
        when(gateway.findPayment(502L)).thenReturn(Optional.empty());

        mvc.perform(notice("merchant_order", "501")).andExpect(status().isOk());
        mvc.perform(notice("payment", "not-a-number")).andExpect(status().isOk());
        mvc.perform(notice("payment", "502")).andExpect(status().isOk());

        verify(gateway, never()).findPayment(501L); // the merchant_order notice must not be read as a charge
        assertThat(orderStatus()).isEqualTo("PENDING");
    }

    @Test
    void aProviderFailureAsksForARetry() throws Exception {
        when(gateway.findPayment(503L)).thenThrow(new PaymentGatewayException("down"));

        mvc.perform(notice("payment", "503"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("MP_ERROR"));
    }
}
