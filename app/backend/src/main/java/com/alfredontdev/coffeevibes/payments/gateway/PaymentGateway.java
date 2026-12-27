package com.alfredontdev.coffeevibes.payments.gateway;

import java.util.List;
import java.util.Optional;

/** Every method throws {@link PaymentGatewayException} when the provider cannot be reached or refuses. */
public interface PaymentGateway {

    CreatedPreference createPreference(PreferenceDraft draft);

    Optional<GatewayPayment> findPayment(long paymentId);

    /** Newest first. */
    List<GatewayPayment> searchPayments(Integer orderId);
}
