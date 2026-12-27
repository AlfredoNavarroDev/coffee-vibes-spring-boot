package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PaymentResponseTest {

    private static Payment payment(String mpId, PaymentStatus status) {
        Payment p = new Payment(1, new BigDecimal("10"));
        p.setMpPaymentId(mpId);
        p.setStatus(status);
        return p;
    }

    @Test
    void theFirstApprovedWins() {
        var found = PaymentResponse.current(List.of(payment("1", PaymentStatus.REJECTED),
                payment("2", PaymentStatus.APPROVED), payment("3", PaymentStatus.APPROVED)));

        assertThat(found).get().extracting(PaymentResponse::mpPaymentId).isEqualTo("2");
    }

    @Test
    void withoutAnApprovedOneTheMostRecentWins() {
        var found = PaymentResponse.current(List.of(payment("1", PaymentStatus.REJECTED),
                payment("2", PaymentStatus.PENDING)));

        assertThat(found).get().extracting(PaymentResponse::mpPaymentId).isEqualTo("2");
        assertThat(found.orElseThrow().amount()).hasToString("10.00");
        assertThat(PaymentResponse.current(List.of())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"approved,APPROVED", "rejected,REJECTED", "cancelled,REJECTED", "refunded,REFUNDED",
            "charged_back,REFUNDED", "in_process,PENDING", "in_mediation,PENDING", "pending,PENDING"})
    void mapsMercadoPagoStatuses(String raw, PaymentStatus expected) {
        assertThat(PaymentStatus.fromGateway(raw)).isEqualTo(expected);
    }
}
