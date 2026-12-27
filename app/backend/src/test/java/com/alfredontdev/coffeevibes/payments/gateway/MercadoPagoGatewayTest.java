package com.alfredontdev.coffeevibes.payments.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mercadopago.resources.payment.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MercadoPagoGatewayTest {

    @Test
    void buildsThePreferenceRequest() {
        var draft = new PreferenceDraft(5, List.of(new PreferenceDraft.Line("Latte", 2, new BigDecimal("6.00"))),
                Instant.parse("2026-12-26T12:00:00Z"), "http://front/pedidos/5");

        var request = MercadoPagoGateway.toRequest(draft);

        assertThat(request.getExternalReference()).isEqualTo("5");
        assertThat(request.getItems()).singleElement().satisfies(i -> {
            assertThat(i.getTitle()).isEqualTo("Latte");
            assertThat(i.getQuantity()).isEqualTo(2);
            assertThat(i.getUnitPrice()).isEqualByComparingTo("6.00");
            assertThat(i.getCurrencyId()).isEqualTo("PEN");
        });
        assertThat(request.getBackUrls().getSuccess()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getBackUrls().getFailure()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getBackUrls().getPending()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getExpires()).isTrue();
        assertThat(request.getExpirationDateTo().toInstant()).isEqualTo(draft.expiresAt());
        assertThat(request.getPaymentMethods().getExcludedPaymentTypes())
                .extracting(t -> t.getId()).containsExactly("ticket", "atm");
        assertThat(request.getNotificationUrl()).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = {"12,12", "abc,null", "null,null"}, nullValues = "null")
    void readsTheOrderFromTheExternalReference(String reference, Integer orderId) {
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(99L);
        when(payment.getExternalReference()).thenReturn(reference);
        when(payment.getStatus()).thenReturn("approved");

        GatewayPayment mapped = MercadoPagoGateway.toGatewayPayment(payment);

        assertThat(mapped.id()).isEqualTo("99");
        assertThat(mapped.orderId()).isEqualTo(orderId);
    }

    @Test
    void readsAmountCurrencyAndCreationDate() {
        Payment payment = mock(Payment.class);
        when(payment.getTransactionAmount()).thenReturn(new BigDecimal("9.50"));
        when(payment.getCurrencyId()).thenReturn("PEN");
        when(payment.getDateCreated()).thenReturn(OffsetDateTime.parse("2026-12-26T08:00:00.000-04:00"));

        GatewayPayment mapped = MercadoPagoGateway.toGatewayPayment(payment);

        assertThat(mapped.amount()).isEqualByComparingTo("9.50");
        assertThat(mapped.currency()).isEqualTo("PEN");
        assertThat(mapped.createdAt()).isEqualTo(Instant.parse("2026-12-26T12:00:00Z"));
    }

    @Test
    void treatsAMissingStatusAsPending() {
        Payment payment = mock(Payment.class);

        GatewayPayment mapped = MercadoPagoGateway.toGatewayPayment(payment);

        assertThat(mapped.status()).isEqualTo("pending");
        assertThat(mapped.createdAt()).isNull();
    }

    @Test
    void failsClearlyWithoutAnAccessToken() {
        var gateway = new MercadoPagoGateway(new MercadoPagoProperties("", "", false));

        assertThatThrownBy(() -> gateway.searchPayments(1)).isInstanceOf(PaymentGatewayException.class)
                .hasMessage("MP_ACCESS_TOKEN no está configurado");
    }
}
