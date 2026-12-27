package com.alfredontdev.coffeevibes.payments.gateway;

import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * A charge as the provider reports it. {@code orderId} is null when its reference is not one of ours;
 * {@code createdAt} is null when the provider sends no creation date.
 */
public record GatewayPayment(String id, Integer orderId, String status, BigDecimal amount, String currency,
                             Instant createdAt) {

    public PaymentStatus paymentStatus() {
        return PaymentStatus.fromGateway(status);
    }
}
