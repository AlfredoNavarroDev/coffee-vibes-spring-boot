package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.service.WebhookSignature;
import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    // printf 'id:abc123;request-id:req-1;ts:1700000000;' | openssl dgst -sha256 -hmac test-secret
    private static final String SIGNED = "6c496ca9e1d426b70be9a287cae12bf859b06b4f80446e66bc067d73da7b634b";

    private final WebhookSignature signature =
            new WebhookSignature(new MercadoPagoProperties("t", "test-secret", false));

    static String sign(String manifest, String secret) {
        try {
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    "HmacSHA256"));
            return java.util.HexFormat.of()
                    .formatHex(mac.doFinal(manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void acceptsTheDocumentedManifestWithTheIdInLowerCase() {
        assertThat(signature.isValid("ts=1700000000,v1=" + SIGNED, "req-1", "ABC123")).isTrue();
    }

    @Test
    void leavesOutTheMissingParts() {
        String header = "ts=5, v1=" + sign("id:9;ts:5;", "test-secret");

        assertThat(signature.isValid(header, null, "9")).isTrue();
    }

    @Test
    void rejectsAnythingElse() {
        assertThat(signature.isValid("ts=1700000000,v1=" + SIGNED, "req-2", "abc123")).isFalse();
        assertThat(signature.isValid("ts=1700000000,v1=00", "req-1", "abc123")).isFalse();
        assertThat(signature.isValid("v1=" + SIGNED, "req-1", "abc123")).isFalse();
        assertThat(signature.isValid("garbage", "req-1", "abc123")).isFalse();
        assertThat(signature.isValid(null, "req-1", "abc123")).isFalse();
    }

    @Test
    void rejectsEverythingWithoutASecret() {
        var unconfigured = new WebhookSignature(new MercadoPagoProperties("t", "", false));

        assertThat(unconfigured.isValid("ts=5,v1=" + SIGNED, "req-1", "abc123")).isFalse();
    }
}
