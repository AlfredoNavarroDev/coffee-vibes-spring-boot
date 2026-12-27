package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentProperties;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.payments.service.PendingOrderExpiry;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PendingOrderExpiryTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;
    @Mock OrderService orderService;
    @Mock PaymentRecorder recorder;
    @Mock PaymentGateway gateway;

    private static final Instant CHARGED_AT = Instant.now();

    private PendingOrderExpiry expiry;

    @BeforeEach
    void setUp() {
        expiry = new PendingOrderExpiry(orders, payments, orderService, recorder, gateway,
                new PaymentProperties(Duration.ofMinutes(60), "http://front"));
    }

    private void expired(Integer... ids) {
        when(orders.findIdsByStatusCreatedBefore(eq(OrderStatus.PENDING), any())).thenReturn(List.of(ids));
    }

    private static GatewayPayment charge(String status) {
        return new GatewayPayment("1", 1, status, BigDecimal.TEN, "PEN", CHARGED_AT);
    }

    @Test
    void waitsTheTtlPlusFifteenMinutes() {
        expired();

        expiry.run();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(orders).findIdsByStatusCreatedBefore(eq(OrderStatus.PENDING), cutoff.capture());
        assertThat(Duration.between(cutoff.getValue(), Instant.now()))
                .isBetween(Duration.ofMinutes(75), Duration.ofMinutes(76));
    }

    @Test
    void cancelsWithoutAskingWhenThereWasNoAttempt() {
        expired(1);

        expiry.run();

        verify(orderService).updateStatus(1, OrderStatus.CANCELLED);
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @CsvSource({"approved,false", "in_process,false", "rejected,true"})
    void dependsOnWhatTheProviderSays(String status, boolean cancelled) {
        expired(1);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenReturn(List.of(charge(status)));
        when(recorder.apply(charge(status))).thenReturn(true);

        expiry.run();

        verify(recorder).apply(charge(status));
        verify(orderService, org.mockito.Mockito.times(cancelled ? 1 : 0)).updateStatus(1, OrderStatus.CANCELLED);
    }

    @Test
    void aFailureLeavesThatOrderAndGoesOnWithTheRest() {
        expired(1, 2, 3);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenThrow(new PaymentGatewayException("down"));
        when(orderService.updateStatus(2, OrderStatus.CANCELLED)).thenThrow(new BadRequestException("paid"));

        expiry.run();

        verify(orderService, never()).updateStatus(1, OrderStatus.CANCELLED);
        verify(orderService).updateStatus(3, OrderStatus.CANCELLED);
    }

    private void storedRow(int orderId, PaymentStatus status, String mpPaymentId) {
        Payment row = new Payment(orderId, BigDecimal.TEN);
        row.setStatus(status);
        row.setMpPaymentId(mpPaymentId);
        when(payments.existsByOrderId(orderId)).thenReturn(true);
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId)).thenReturn(List.of(row));
    }

    /** Our own rows show money even when the provider's search does not list it. */
    @ParameterizedTest
    @CsvSource({"APPROVED", "PENDING"})
    void keepsAnOrderWhoseStoredChargeTheSearchDoesNotList(PaymentStatus status) {
        expired(1);
        storedRow(1, status, "1");

        expiry.run();

        verify(orderService, never()).updateStatus(1, OrderStatus.CANCELLED);
    }

    @Test
    void aPreferenceAloneDoesNotHoldTheOrder() {
        expired(1);
        storedRow(1, PaymentStatus.PENDING, null);

        expiry.run();

        verify(gateway).searchPayments(1);
        verify(orderService).updateStatus(1, OrderStatus.CANCELLED);
    }

    @Test
    void aChargeThatCannotBeAppliedKeepsItsOrderAndGoesOnWithTheNext() {
        expired(1, 2);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenReturn(List.of(charge("rejected")));
        doThrow(new IllegalStateException("db")).when(recorder).apply(charge("rejected"));

        expiry.run();

        verify(orderService, never()).updateStatus(1, OrderStatus.CANCELLED);
        verify(orderService).updateStatus(2, OrderStatus.CANCELLED);
    }

    @Test
    void appliesEveryChargeOldestFirstAndKeepsAnApprovedOrder() {
        expired(1);
        when(payments.existsByOrderId(1)).thenReturn(true);
        GatewayPayment newest = new GatewayPayment("2", 1, "rejected", BigDecimal.TEN, "PEN", CHARGED_AT);
        when(gateway.searchPayments(1)).thenReturn(List.of(newest, charge("approved")));
        when(recorder.apply(any())).thenReturn(true);

        expiry.run();

        InOrder applied = inOrder(recorder);
        applied.verify(recorder).apply(charge("approved"));
        applied.verify(recorder).apply(newest);
        verify(orderService, never()).updateStatus(1, OrderStatus.CANCELLED);
    }

    @Test
    void aChargeThatIsNotOfThisOrderDoesNotHoldIt() {
        expired(1);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenReturn(List.of(charge("approved")));
        when(recorder.apply(charge("approved"))).thenReturn(false);

        expiry.run();

        verify(orderService).updateStatus(1, OrderStatus.CANCELLED);
    }
}
