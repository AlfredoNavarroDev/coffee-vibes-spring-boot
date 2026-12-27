package com.alfredontdev.coffeevibes.payments.entity;

/** Declaration order is the rank: a payment only moves forward, so late or repeated notices do nothing. */
public enum PaymentStatus {
    PENDING, REJECTED, APPROVED, REFUNDED;

    public static PaymentStatus fromGateway(String status) {
        return switch (status) {
            case "approved" -> APPROVED;
            case "rejected", "cancelled" -> REJECTED;
            case "refunded", "charged_back" -> REFUNDED;
            default -> PENDING;
        };
    }
}
