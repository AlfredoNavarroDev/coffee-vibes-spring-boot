package com.alfredontdev.coffeevibes.auth.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GoogleApiTokenVerifierTest {

    private static GoogleIdToken.Payload payload(String sub, String email, Boolean verified, String name) {
        GoogleIdToken.Payload p = new GoogleIdToken.Payload();
        p.setSubject(sub);
        p.setEmail(email);
        p.setEmailVerified(verified);
        p.set("name", name);
        return p;
    }

    private static void assertAppError(Runnable call, HttpStatus status, String code, String message) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    @Test
    void withoutClientIdGoogleLoginIsNotConfigured() {
        var verifier = new GoogleApiTokenVerifier(new GoogleProperties(""));

        assertAppError(() -> verifier.verify("abc"), HttpStatus.INTERNAL_SERVER_ERROR,
                "GOOGLE_AUTH_NOT_CONFIGURED", "Google Login no está configurado");
    }

    @Test
    void malformedCredentialCannotBeVerified() {
        var verifier = new GoogleApiTokenVerifier(new GoogleProperties("client-id"));

        assertAppError(() -> verifier.verify("abc"), HttpStatus.UNAUTHORIZED,
                "INVALID_GOOGLE_TOKEN", "No se pudo verificar Google Login");
    }

    @Test
    void payloadBecomesAnIdentity() {
        assertThat(GoogleApiTokenVerifier.toIdentity(payload("s", "ana@x.com", true, "Ana")))
                .isEqualTo(new GoogleIdentity("s", "ana@x.com", "Ana"));
        assertThat(GoogleApiTokenVerifier.toIdentity(payload("s", "ana@x.com", true, null)).name())
                .isEqualTo("ana");
    }

    @Test
    void incompletePayloadIsRejected() {
        for (var bad : new GoogleIdToken.Payload[] {
                payload(null, "a@x.com", true, "A"),
                payload("s", null, true, "A"),
                payload("s", "a@x.com", false, "A"),
                payload("s", "a@x.com", null, "A")}) {
            assertAppError(() -> GoogleApiTokenVerifier.toIdentity(bad), HttpStatus.UNAUTHORIZED,
                    "INVALID_GOOGLE_TOKEN", "Token de Google inválido");
        }
    }
}
