package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PreferenceDraft;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every database step of a payment. Writes lock the order row first, which serializes the webhook, verify,
 * the expiry job and the administrator. Nothing here calls the provider.
 */
@Service
public class PaymentRecorder {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecorder.class);
    private static final String CURRENCY = "PEN";
    /** How far the provider's clock may run behind ours before a charge counts as older than the order. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final PaymentProperties properties;

    public PaymentRecorder(OrderRepository orders, PaymentRepository payments, PaymentProperties properties) {
        this.orders = orders;
        this.payments = payments;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PreferenceDraft draft(Integer orderId, Integer userId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        if (!order.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para pagar este pedido");
        }
        requirePending(order);
        requireNoChargeInReview(orderId);
        Instant expiresAt = order.getCreatedAt().plus(properties.orderTtl());
        if (!expiresAt.isAfter(Instant.now())) {
            throw invalidStatus("El pedido venció, vuelve a crearlo");
        }
        List<PreferenceDraft.Line> lines = new ArrayList<>();
        for (OrderItem item : order.getItems()) {
            String title = item.getSize() == null ? item.getProductName()
                    : item.getProductName() + " - " + item.getSize();
            // exact: totalPrice was computed as unit price times quantity
            lines.add(new PreferenceDraft.Line(title, item.getQuantity(), item.getTotalPrice()
                    .divide(BigDecimal.valueOf(item.getQuantity()), 2, RoundingMode.HALF_UP)));
        }
        if (order.getDeliveryFee().signum() > 0) {
            lines.add(new PreferenceDraft.Line("Costo de envio", 1, order.getDeliveryFee()));
        }
        return new PreferenceDraft(orderId, lines, expiresAt, properties.frontendUrl() + "/pedidos/" + orderId);
    }

    @Transactional
    public void savePreference(Integer orderId, String preferenceId) {
        Order order = orders.findForUpdateById(orderId)
                .orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        requirePending(order); // it may have been cancelled while the provider was answering
        requireNoChargeInReview(orderId);
        Payment row = openRow(orderId).orElseGet(() -> new Payment(orderId, order.getTotal()));
        row.setMpPreferenceId(preferenceId);
        row.setAmount(order.getTotal());
        payments.save(row);
    }

    /**
     * Idempotent: applying the same charge again changes nothing. Returns false, storing nothing, when the charge
     * is not this order's; callers must then leave it out of whatever they report or decide.
     */
    @Transactional
    public boolean apply(GatewayPayment charge) {
        Optional<Order> found = charge.orderId() == null ? Optional.empty()
                : orders.findForUpdateById(charge.orderId());
        if (found.isEmpty()) {
            log.warn("Payment {} does not belong to any order", charge.id());
            return false;
        }
        Order order = found.get();
        // the reference is only the order id, and ids restart in a new database: an older charge is another order's
        if (charge.createdAt() != null && charge.createdAt().isBefore(order.getCreatedAt().minus(CLOCK_SKEW))) {
            log.warn("Ignoring payment {} for order {}: it was created before the order", charge.id(),
                    order.getId());
            return false;
        }
        Payment row = payments.findByMpPaymentId(charge.id())
                .or(() -> openRow(order.getId()))
                .orElseGet(() -> new Payment(order.getId(), order.getTotal()));
        if (!row.getOrderId().equals(order.getId())) {
            log.error("Payment {} is already stored for order {}, not {}", charge.id(), row.getOrderId(),
                    order.getId());
            return false;
        }
        PaymentStatus next = charge.paymentStatus();
        boolean advances = next.compareTo(row.getStatus()) > 0;
        row.setMpPaymentId(charge.id());
        if (advances) {
            row.setStatus(next);
            if (charge.amount() != null && charge.amount().signum() >= 0) {
                row.setAmount(charge.amount());
            }
        }
        payments.save(row);
        if (advances && next == PaymentStatus.APPROVED) {
            markPaid(order, charge);
        } else if (advances && next == PaymentStatus.REFUNDED) {
            log.warn("Payment {} of order {} was refunded; the order stays {}", charge.id(), order.getId(),
                    order.getStatus());
        }
        return true;
    }

    private void markPaid(Order order, GatewayPayment charge) {
        if (order.getStatus() != OrderStatus.PENDING) {
            log.error("Refund needed: payment {} approved for order {} which is {}", charge.id(),
                    order.getId(), order.getStatus());
        } else if (charge.amount() == null || charge.amount().compareTo(order.getTotal()) != 0
                || !CURRENCY.equals(charge.currency())) {
            log.error("Payment {} is {} {} but order {} costs {} {}", charge.id(), charge.amount(),
                    charge.currency(), order.getId(), order.getTotal(), CURRENCY);
        } else {
            order.setStatus(OrderStatus.PAID);
        }
    }

    private Optional<Payment> openRow(Integer orderId) {
        return payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                .filter(p -> p.getMpPaymentId() == null)
                .findFirst();
    }

    /** A second checkout while the first charge is still undecided can end up charging twice. */
    private void requireNoChargeInReview(Integer orderId) {
        boolean inReview = payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                .anyMatch(p -> p.getStatus() == PaymentStatus.PENDING && p.getMpPaymentId() != null);
        if (inReview) {
            throw invalidStatus("Tu pago está en revisión");
        }
    }

    private static void requirePending(Order order) {
        if (order.getStatus() != OrderStatus.PENDING) {
            throw invalidStatus("El pedido no esta pendiente de pago");
        }
    }

    private static AppException invalidStatus(String message) {
        return new AppException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", message);
    }
}
