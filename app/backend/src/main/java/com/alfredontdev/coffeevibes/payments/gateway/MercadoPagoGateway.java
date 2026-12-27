package com.alfredontdev.coffeevibes.payments.gateway;

import com.mercadopago.client.payment.PaymentClient;
import com.mercadopago.client.preference.PreferenceBackUrlsRequest;
import com.mercadopago.client.preference.PreferenceClient;
import com.mercadopago.client.preference.PreferenceItemRequest;
import com.mercadopago.client.preference.PreferencePaymentMethodsRequest;
import com.mercadopago.client.preference.PreferencePaymentTypeRequest;
import com.mercadopago.client.preference.PreferenceRequest;
import com.mercadopago.core.MPRequestOptions;
import com.mercadopago.exceptions.MPApiException;
import com.mercadopago.exceptions.MPException;
import com.mercadopago.net.MPSearchRequest;
import com.mercadopago.resources.payment.Payment;
import com.mercadopago.resources.preference.Preference;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class MercadoPagoGateway implements PaymentGateway {

    private static final int TIMEOUT_MS = 10_000;

    private final MercadoPagoProperties properties;

    public MercadoPagoGateway(MercadoPagoProperties properties) {
        this.properties = properties;
    }

    @Override
    public CreatedPreference createPreference(PreferenceDraft draft) {
        MPRequestOptions options = options();
        try {
            Preference preference = new PreferenceClient().create(toRequest(draft), options);
            return new CreatedPreference(preference.getId(), preference.getInitPoint(),
                    preference.getSandboxInitPoint());
        } catch (MPApiException e) {
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    @Override
    public Optional<GatewayPayment> findPayment(long paymentId) {
        MPRequestOptions options = options();
        try {
            return Optional.of(toGatewayPayment(new PaymentClient().get(paymentId, options)));
        } catch (MPApiException e) {
            if (e.getStatusCode() == 404) {
                return Optional.empty();
            }
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    @Override
    public List<GatewayPayment> searchPayments(Integer orderId) {
        MPRequestOptions options = options();
        MPSearchRequest request = MPSearchRequest.builder()
                .filters(Map.of("external_reference", String.valueOf(orderId),
                        "sort", "date_created", "criteria", "desc"))
                .limit(50)
                .offset(0)
                .build();
        try {
            return new PaymentClient().search(request, options).getResults().stream()
                    .map(MercadoPagoGateway::toGatewayPayment)
                    .toList();
        } catch (MPApiException e) {
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    /** No notification_url: the webhook is configured in the Mercado Pago panel, which signs it. */
    static PreferenceRequest toRequest(PreferenceDraft draft) {
        List<PreferenceItemRequest> items = draft.lines().stream()
                .map(line -> PreferenceItemRequest.builder()
                        .title(line.title())
                        .quantity(line.quantity())
                        .unitPrice(line.unitPrice())
                        .currencyId("PEN")
                        .build())
                .toList();
        return PreferenceRequest.builder()
                .items(items)
                .externalReference(String.valueOf(draft.orderId()))
                .backUrls(PreferenceBackUrlsRequest.builder()
                        .success(draft.returnUrl())
                        .failure(draft.returnUrl())
                        .pending(draft.returnUrl())
                        .build())
                .expires(true)
                .expirationDateTo(draft.expiresAt().atOffset(ZoneOffset.UTC))
                // offline methods would let money arrive days after the order expired
                .paymentMethods(PreferencePaymentMethodsRequest.builder()
                        .excludedPaymentTypes(List.of(
                                PreferencePaymentTypeRequest.builder().id("ticket").build(),
                                PreferencePaymentTypeRequest.builder().id("atm").build()))
                        .build())
                .build();
    }

    static GatewayPayment toGatewayPayment(Payment payment) {
        return new GatewayPayment(String.valueOf(payment.getId()), orderId(payment.getExternalReference()),
                Objects.requireNonNullElse(payment.getStatus(), "pending"),
                payment.getTransactionAmount(), payment.getCurrencyId(),
                payment.getDateCreated() == null ? null : payment.getDateCreated().toInstant());
    }

    private static Integer orderId(String reference) {
        try {
            return reference == null ? null : Integer.valueOf(reference);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // the token goes with each request: the SDK's global setter is shared mutable state
    private MPRequestOptions options() {
        String token = properties.accessToken();
        if (token == null || token.isBlank()) {
            throw new PaymentGatewayException("MP_ACCESS_TOKEN no está configurado");
        }
        return MPRequestOptions.builder()
                .accessToken(token)
                .connectionTimeout(TIMEOUT_MS)
                .connectionRequestTimeout(TIMEOUT_MS)
                .socketTimeout(TIMEOUT_MS)
                .build();
    }

    private static PaymentGatewayException refused(MPApiException e) {
        String body = e.getApiResponse() == null ? "" : e.getApiResponse().getContent();
        return new PaymentGatewayException("Mercado Pago respondió " + e.getStatusCode() + ": " + body, e);
    }
}
