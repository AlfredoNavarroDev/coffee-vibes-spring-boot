package com.alfredontdev.coffeevibes.payments.gateway;

import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import java.math.BigDecimal;

/** A charge as the provider reports it. {@code orderId} is null when its reference is not one of ours. */
public record GatewayPayment(String id, Integer orderId, String status, BigDecimal amount, String currency) {

    public PaymentStatus paymentStatus() {
        return PaymentStatus.fromGateway(status);
    }
}
