package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cancels orders nobody paid, so they stop holding stock. */
@Component
public class PendingOrderExpiry {

    /** Margin after the checkout link expires, for a charge made at the last minute. */
    private static final Duration GRACE = Duration.ofMinutes(15);
    private static final Logger log = LoggerFactory.getLogger(PendingOrderExpiry.class);

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final OrderService orderService;
    private final PaymentRecorder recorder;
    private final PaymentGateway gateway;
    private final PaymentProperties properties;

    public PendingOrderExpiry(OrderRepository orders, PaymentRepository payments, OrderService orderService,
                              PaymentRecorder recorder, PaymentGateway gateway, PaymentProperties properties) {
        this.orders = orders;
        this.payments = payments;
        this.orderService = orderService;
        this.recorder = recorder;
        this.gateway = gateway;
        this.properties = properties;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT5M")
    public void run() {
        Instant cutoff = Instant.now().minus(properties.orderTtl()).minus(GRACE);
        for (Integer id : orders.findIdsByStatusCreatedBefore(OrderStatus.PENDING, cutoff)) {
            try {
                if (!moneyMayBeOnTheWay(id)) {
                    orderService.updateStatus(id, OrderStatus.CANCELLED);
                    log.info("Order {} expired unpaid", id);
                }
            } catch (BadRequestException e) {
                log.debug("Order {} stopped being pending", id);
            } catch (RuntimeException e) {
                log.warn("Could not expire order {}, will retry", id, e);
            }
        }
    }

    /** Asks the provider about orders that reached checkout, applying whatever it reports. */
    private boolean moneyMayBeOnTheWay(Integer orderId) {
        if (!payments.existsByOrderId(orderId)) {
            return false;
        }
        List<GatewayPayment> charges = gateway.searchPayments(orderId).reversed().stream()
                .filter(recorder::apply) // oldest first; charges that are not this order's drop out
                .toList();
        // our own rows too: the provider's search can lag behind a charge a webhook or verify already stored
        return charges.stream().map(GatewayPayment::paymentStatus)
                .anyMatch(s -> s == PaymentStatus.APPROVED || s == PaymentStatus.PENDING)
                || payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                        .anyMatch(PendingOrderExpiry::holdsMoney);
    }

    /** A pending row without a charge id is only a preference. */
    private static boolean holdsMoney(Payment row) {
        return row.getStatus() == PaymentStatus.APPROVED
                || row.getStatus() == PaymentStatus.PENDING && row.getMpPaymentId() != null;
    }
}
