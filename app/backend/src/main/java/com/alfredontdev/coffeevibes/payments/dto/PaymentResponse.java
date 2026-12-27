package com.alfredontdev.coffeevibes.payments.dto;

import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public record PaymentResponse(
        Integer id,
        Integer orderId,
        String mpPaymentId,
        String mpPreferenceId,
        PaymentStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        Instant createdAt,
        Instant updatedAt) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getOrderId(), p.getMpPaymentId(), p.getMpPreferenceId(),
                p.getStatus(), p.getAmount().setScale(2, RoundingMode.HALF_UP), p.getCreatedAt(), p.getUpdatedAt());
    }

    /** The one payment the API shows: the first approved attempt, else the newest. Oldest first in. */
    public static Optional<PaymentResponse> current(List<Payment> attempts) {
        return attempts.stream()
                .filter(p -> p.getStatus() == PaymentStatus.APPROVED)
                .findFirst()
                .or(() -> attempts.isEmpty() ? Optional.empty() : Optional.of(attempts.getLast()))
                .map(PaymentResponse::from);
    }
}
