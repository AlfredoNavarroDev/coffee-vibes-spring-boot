package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.dto.PreferenceResponse;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.CreatedPreference;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Not @Transactional: provider calls must not hold a connection or a row lock. */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final PaymentRecorder recorder;
    private final PaymentGateway gateway;
    private final MercadoPagoProperties mercadoPago;

    public PaymentService(OrderRepository orders, PaymentRepository payments, PaymentRecorder recorder,
                          PaymentGateway gateway, MercadoPagoProperties mercadoPago) {
        this.orders = orders;
        this.payments = payments;
        this.recorder = recorder;
        this.gateway = gateway;
        this.mercadoPago = mercadoPago;
    }

    public PreferenceResponse createPreference(Integer userId, Integer orderId) {
        var draft = recorder.draft(orderId, userId);
        CreatedPreference preference = ask(() -> gateway.createPreference(draft),
                HttpStatus.INTERNAL_SERVER_ERROR, "PAYMENT_ERROR", "Error al crear la preferencia de pago");
        recorder.savePreference(orderId, preference.id());
        return new PreferenceResponse(preference.id(),
                mercadoPago.sandbox() ? preference.sandboxInitPoint() : preference.initPoint(),
                preference.sandboxInitPoint());
    }

    public PaymentResponse get(Integer userId, Integer orderId) {
        ownOrder(userId, orderId);
        return PaymentResponse.current(payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId))
                .orElseThrow(() -> new NotFoundException("Pago no encontrado"));
    }

    public VerifyResponse verify(Integer userId, Integer orderId) {
        Order order = ownOrder(userId, orderId);
        List<Payment> attempts = order.getStatus() == OrderStatus.CANCELLED ? List.of()
                : payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        if (order.getStatus() != OrderStatus.PENDING) {
            boolean approved = attempts.stream().anyMatch(p -> p.getStatus() == PaymentStatus.APPROVED);
            // the frontend reads anything but APPROVED or PENDING as a rejection
            String status = approved ? PaymentStatus.APPROVED.name() : order.getStatus().name();
            return new VerifyResponse(status, null, true, null);
        }
        if (attempts.isEmpty()) {
            throw new NotFoundException("No hay una preferencia de pago para este pedido");
        }
        // oldest first, so the first attempt takes the open row; charges that are not this order's drop out
        List<GatewayPayment> charges = fromProvider(() -> gateway.searchPayments(orderId)).reversed().stream()
                .filter(recorder::apply)
                .toList()
                .reversed();
        if (charges.isEmpty()) {
            return new VerifyResponse(PaymentStatus.PENDING.name(), null, null,
                    "No se encontraron pagos en Mercado Pago");
        }
        GatewayPayment shown = charges.stream()
                .filter(c -> c.paymentStatus() == PaymentStatus.APPROVED)
                .findFirst()
                .orElse(charges.getFirst());
        return new VerifyResponse(shown.paymentStatus().name(), shown.status(), null, null);
    }

    /** Only the id comes from the caller; the charge itself is read from the provider. */
    public void receive(long chargeId) {
        fromProvider(() -> gateway.findPayment(chargeId)).ifPresent(recorder::apply);
    }

    private Order ownOrder(Integer userId, Integer orderId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        if (!order.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para ver este pago");
        }
        return order;
    }

    private static <T> T fromProvider(Supplier<T> call) {
        return ask(call, HttpStatus.BAD_GATEWAY, "MP_ERROR", "Error al consultar Mercado Pago");
    }

    /** The provider's own message is logged, never returned. */
    private static <T> T ask(Supplier<T> call, HttpStatus status, String code, String message) {
        try {
            return call.get();
        } catch (PaymentGatewayException e) {
            log.error("Mercado Pago call failed", e);
            throw new AppException(status, code, message);
        }
    }
}
