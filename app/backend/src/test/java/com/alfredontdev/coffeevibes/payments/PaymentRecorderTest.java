package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PreferenceDraft;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentProperties;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentRecorderTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;

    private PaymentRecorder recorder;
    private Order order;
    private final List<Payment> attempts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        recorder = new PaymentRecorder(orders, payments,
                new PaymentProperties(Duration.ofMinutes(60), "http://front"));
        order = new Order();
        order.setId(1);
        order.setUserId(7);
        order.setDeliveryFee(new BigDecimal("5.00"));
        order.setTotal(new BigDecimal("17.00"));
        order.setCreatedAt(Instant.now());
        OrderItem item = new OrderItem();
        item.setProductName("Latte");
        item.setSize(Size.LARGE);
        item.setQuantity(2);
        item.setTotalPrice(new BigDecimal("12.00"));
        order.addItem(item);
        lenient().when(orders.findForUpdateById(1)).thenReturn(Optional.of(order));
        lenient().when(orders.findById(1)).thenReturn(Optional.of(order));
        lenient().when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(attempts);
    }

    private static GatewayPayment charge(String status, String amount) {
        return new GatewayPayment("99", 1, status, new BigDecimal(amount), "PEN", Instant.now());
    }

    private Payment stored(String mpId, PaymentStatus status) {
        Payment p = new Payment(1, new BigDecimal("17.00"));
        p.setMpPaymentId(mpId);
        p.setStatus(status);
        attempts.add(p);
        lenient().when(payments.findByMpPaymentId(mpId)).thenReturn(Optional.ofNullable(mpId == null ? null : p));
        return p;
    }

    private Payment saved() {
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void anApprovedChargeFillsTheOpenRowAndPaysTheOrder() {
        Payment open = stored(null, PaymentStatus.PENDING);

        recorder.apply(charge("approved", "17.00"));

        assertThat(saved()).isSameAs(open);
        assertThat(open.getMpPaymentId()).isEqualTo("99");
        assertThat(open.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(orders).findForUpdateById(1); // the write must go through the locked read
    }

    @Test
    void aRepeatedNoticeChangesNothing() {
        stored("99", PaymentStatus.APPROVED);
        order.setStatus(OrderStatus.PREPARING);

        recorder.apply(charge("approved", "17.00"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PREPARING);
    }

    /** The order is still PENDING, so only the "status advanced" gate keeps the repeat from paying it. */
    @Test
    void aRepeatedApprovalDoesNotActOnTheOrderAgain() {
        stored("99", PaymentStatus.APPROVED);

        recorder.apply(charge("approved", "17.00"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void aRefundMarksThePaymentAndLeavesTheOrder() {
        Payment p = stored("99", PaymentStatus.APPROVED);
        order.setStatus(OrderStatus.PAID);

        recorder.apply(charge("refunded", "17.00"));

        assertThat(saved().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aChargeStoredForAnotherOrderIsNotSaved() {
        Payment other = new Payment(2, new BigDecimal("17.00"));
        other.setMpPaymentId("99");
        when(payments.findByMpPaymentId("99")).thenReturn(Optional.of(other));

        recorder.apply(charge("approved", "17.00"));

        verify(payments, never()).save(any());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void aStaleNoticeDoesNotMoveThePaymentBack() {
        Payment p = stored("99", PaymentStatus.APPROVED);

        recorder.apply(charge("in_process", "17.00"));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void aRejectionLeavesTheOrderPending() {
        recorder.apply(charge("rejected", "17.00"));

        assertThat(saved().getStatus()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLED", "PAID", "DELIVERED"})
    void aChargeForAnOrderThatIsNotPendingIsOnlyRecorded(OrderStatus status) {
        order.setStatus(status);

        recorder.apply(charge("approved", "17.00"));

        assertThat(saved().getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(order.getStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @CsvSource({"16.99,PEN", "17.00,USD"})
    void aWrongAmountOrCurrencyDoesNotPayTheOrder(String amount, String currency) {
        recorder.apply(new GatewayPayment("99", 1, "approved", new BigDecimal(amount), currency, Instant.now()));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void chargesWithoutAKnownOrderAreIgnored() {
        recorder.apply(new GatewayPayment("99", null, "approved", BigDecimal.TEN, "PEN", Instant.now()));
        recorder.apply(new GatewayPayment("99", 404, "approved", BigDecimal.TEN, "PEN", Instant.now()));

        verify(payments, never()).save(any());
    }

    @Test
    void draftsOneLinePerItemPlusTheDeliveryFee() {
        PreferenceDraft draft = recorder.draft(1, 7);

        assertThat(draft.lines()).containsExactly(
                new PreferenceDraft.Line("Latte - LARGE", 2, new BigDecimal("6.00")),
                new PreferenceDraft.Line("Costo de envio", 1, new BigDecimal("5.00")));
        assertThat(draft.returnUrl()).isEqualTo("http://front/pedidos/1");
        assertThat(draft.expiresAt()).isEqualTo(order.getCreatedAt().plus(Duration.ofMinutes(60)));
    }

    @Test
    void draftRejectsStrangersPaidAndExpiredOrders() {
        assertThatThrownBy(() -> recorder.draft(1, 8)).isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para pagar este pedido");

        order.setCreatedAt(Instant.now().minus(Duration.ofMinutes(61)));
        assertThatThrownBy(() -> recorder.draft(1, 7)).isInstanceOf(AppException.class)
                .hasMessage("El pedido venció, vuelve a crearlo");

        order.setStatus(OrderStatus.PAID);
        assertThatThrownBy(() -> recorder.draft(1, 7)).isInstanceOf(AppException.class)
                .hasMessage("El pedido no esta pendiente de pago");
    }

    @Test
    void savingAPreferenceReusesTheOpenRow() {
        Payment open = stored(null, PaymentStatus.PENDING);

        recorder.savePreference(1, "pref-2");

        assertThat(saved()).isSameAs(open);
        assertThat(open.getMpPreferenceId()).isEqualTo("pref-2");
    }

    @Test
    void savingAPreferenceAfterAChargeAddsARow() {
        stored("99", PaymentStatus.REJECTED);

        assertThat(recorder.draft(1, 7).orderId()).isEqualTo(1);
        recorder.savePreference(1, "pref-2");

        assertThat(saved().getMpPaymentId()).isNull();
    }

    @Test
    void noSecondCheckoutWhileAChargeIsInReview() {
        Payment inReview = new Payment(1, new BigDecimal("17.00"));
        inReview.setMpPaymentId("55");
        attempts.add(inReview);

        assertThatThrownBy(() -> recorder.draft(1, 7)).hasMessage("Tu pago está en revisión");
        assertThatThrownBy(() -> recorder.savePreference(1, "pref")).hasMessage("Tu pago está en revisión");
        verify(payments, never()).save(any());
    }

    private GatewayPayment approvedAt(Instant createdAt) {
        return new GatewayPayment("99", 1, "approved", new BigDecimal("17.00"), "PEN", createdAt);
    }

    /** Order ids restart in a new database, so the provider may hold older charges with the same reference. */
    @Test
    void aChargeCreatedBeforeTheOrderIsIgnored() {
        Instant beyondTolerance = order.getCreatedAt().minus(Duration.ofMinutes(5)).minusMillis(1);

        assertThat(recorder.apply(approvedAt(beyondTolerance))).isFalse();

        verify(payments, never()).save(any());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void fiveMinutesOfClockDifferenceAreTolerated() {
        assertThat(recorder.apply(approvedAt(order.getCreatedAt().minus(Duration.ofMinutes(5))))).isTrue();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aChargeWithoutCreationDateIsNotIgnored() {
        assertThat(recorder.apply(approvedAt(null))).isTrue();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }
}
