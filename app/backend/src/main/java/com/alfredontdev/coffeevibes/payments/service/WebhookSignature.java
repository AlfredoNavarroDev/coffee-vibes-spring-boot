package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Checks Mercado Pago's "x-signature: ts=...,v1=..." header. The age of "ts" is not checked: replaying a
 * notice has no effect, because the charge is always read from the provider and applied once.
 */
@Component
public class WebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";

    private final MercadoPagoProperties properties;

    public WebhookSignature(MercadoPagoProperties properties) {
        this.properties = properties;
    }

    public boolean isValid(String signature, String requestId, String dataId) {
        String secret = properties.webhookSecret();
        if (signature == null || secret == null || secret.isBlank()) {
            return false;
        }
        Map<String, String> parts = new HashMap<>();
        for (String part : signature.split(",")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2) {
                parts.put(pair[0].strip(), pair[1].strip());
            }
        }
        String ts = parts.get("ts");
        String sent = parts.get("v1");
        if (ts == null || sent == null) {
            return false;
        }
        StringBuilder manifest = new StringBuilder();
        if (dataId != null) {
            manifest.append("id:").append(dataId.toLowerCase(Locale.ROOT)).append(';');
        }
        if (requestId != null) {
            manifest.append("request-id:").append(requestId).append(';');
        }
        manifest.append("ts:").append(ts).append(';');
        // constant time: a plain equals would leak how much of the signature matched
        return MessageDigest.isEqual(hmac(secret, manifest.toString()).getBytes(StandardCharsets.UTF_8),
                sent.getBytes(StandardCharsets.UTF_8));
    }

    private static String hmac(String secret, String manifest) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
