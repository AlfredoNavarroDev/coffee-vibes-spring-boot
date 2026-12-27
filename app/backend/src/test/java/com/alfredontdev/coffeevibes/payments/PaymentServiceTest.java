package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.payments.service.PaymentService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;
    @Mock PaymentRecorder recorder;
    @Mock PaymentGateway gateway;

    private PaymentService service;
    private Order order;

    @BeforeEach
    void setUp() {
        service = new PaymentService(orders, payments, recorder, gateway,
                new MercadoPagoProperties("t", "s", false));
        order = new Order();
        order.setId(1);
        order.setUserId(7);
        when(orders.findById(1)).thenReturn(Optional.of(order));
    }

    private void storedAttempt(PaymentStatus status) {
        Payment p = new Payment(1, BigDecimal.TEN);
        p.setStatus(status);
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(List.of(p));
    }

    private static GatewayPayment charge(String id, String status) {
        return new GatewayPayment(id, 1, status, BigDecimal.TEN, "PEN", Instant.now());
    }

    @Test
    void verifyAppliesEveryChargeAndReportsTheApprovedOne() {
        storedAttempt(PaymentStatus.PENDING);
        GatewayPayment newest = charge("2", "rejected");
        GatewayPayment oldest = charge("1", "approved");
        when(gateway.searchPayments(1)).thenReturn(List.of(newest, oldest));
        when(recorder.apply(any())).thenReturn(true);

        VerifyResponse result = service.verify(7, 1);

        verify(recorder).apply(oldest);
        verify(recorder).apply(newest);
        assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(result.orderStatus()).isEqualTo("approved");
    }

    @Test
    void verifyReportsOnlyTheChargesOfThisOrder() {
        storedAttempt(PaymentStatus.PENDING);
        GatewayPayment current = charge("2", "rejected");
        GatewayPayment old = charge("1", "approved");
        when(gateway.searchPayments(1)).thenReturn(List.of(current, old));
        when(recorder.apply(current)).thenReturn(true);
        when(recorder.apply(old)).thenReturn(false);

        VerifyResponse result = service.verify(7, 1);

        assertThat(result.status()).isEqualTo("REJECTED");
        assertThat(result.orderStatus()).isEqualTo("rejected");
    }

    @Test
    void verifyWithoutChargesStaysPending() {
        storedAttempt(PaymentStatus.PENDING);
        when(gateway.searchPayments(1)).thenReturn(List.of());

        VerifyResponse result = service.verify(7, 1);

        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.message()).isEqualTo("No se encontraron pagos en Mercado Pago");
    }

    @ParameterizedTest
    @CsvSource({"PAID,APPROVED,APPROVED", "DELIVERED,APPROVED,APPROVED", "PAID,PENDING,PAID",
            "CANCELLED,APPROVED,CANCELLED"})
    void verifyOfAProcessedOrderDoesNotAskTheProvider(OrderStatus orderStatus, PaymentStatus attempt,
                                                      String expected) {
        order.setStatus(orderStatus);
        if (orderStatus != OrderStatus.CANCELLED) {
            storedAttempt(attempt);
        }

        VerifyResponse result = service.verify(7, 1);

        assertThat(result.status()).isEqualTo(expected);
        assertThat(result.alreadyProcessed()).isTrue();
        verifyNoInteractions(gateway);
    }

    @Test
    void verifyWithoutAnyAttemptIsNotFound() {
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(List.of());

        assertThatThrownBy(() -> service.verify(7, 1))
                .hasMessage("No hay una preferencia de pago para este pedido");
    }

    @Test
    void providerFailuresBecomeContractErrors() {
        storedAttempt(PaymentStatus.PENDING);
        when(gateway.searchPayments(1)).thenThrow(new PaymentGatewayException("secret detail"));
        when(gateway.createPreference(any())).thenThrow(new PaymentGatewayException("secret detail"));

        assertThatThrownBy(() -> service.verify(7, 1)).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status().value()).isEqualTo(502);
            assertThat(e.code()).isEqualTo("MP_ERROR");
            assertThat(e.getMessage()).isEqualTo("Error al consultar Mercado Pago");
        });
        assertThatThrownBy(() -> service.createPreference(7, 1)).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status().value()).isEqualTo(500);
            assertThat(e.code()).isEqualTo("PAYMENT_ERROR");
            assertThat(e.getMessage()).isEqualTo("Error al crear la preferencia de pago");
        });
        verify(recorder, never()).savePreference(any(), any());
    }
}
