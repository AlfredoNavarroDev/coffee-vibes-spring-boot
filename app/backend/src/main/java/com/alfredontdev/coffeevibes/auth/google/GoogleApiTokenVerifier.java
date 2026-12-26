package com.alfredontdev.coffeevibes.auth.google;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class GoogleApiTokenVerifier implements GoogleTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(GoogleApiTokenVerifier.class);

    private final GoogleIdTokenVerifier verifier; // null when GOOGLE_CLIENT_ID is not set

    public GoogleApiTokenVerifier(GoogleProperties properties) {
        String clientId = properties.clientId();
        this.verifier = clientId == null || clientId.isBlank() ? null
                : new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                        .setAudience(List.of(clientId))
                        .build();
    }

    @Override
    public GoogleIdentity verify(String credential) {
        if (verifier == null) {
            throw new AppException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "GOOGLE_AUTH_NOT_CONFIGURED", "Google Login no está configurado");
        }
        GoogleIdToken token;
        try {
            token = verifier.verify(credential);
        } catch (Exception e) { // parse, signature-fetch and crypto failures all mean "not verified"
            // Solo el mensaje de IOException (descarga de claves); el resto puede hacer eco del token.
            log.warn("Google token verification failed: {}",
                    e instanceof IOException ? e.getClass().getSimpleName() + ": " + e.getMessage()
                            : e.getClass().getSimpleName());
            throw unverifiable();
        }
        if (token == null) {
            log.warn("Google token rejected: revisar audience (GOOGLE_CLIENT_ID), expiración o firma");
            throw unverifiable();
        }
        return toIdentity(token.getPayload());
    }

    static GoogleIdentity toIdentity(GoogleIdToken.Payload payload) {
        String sub = payload.getSubject();
        String email = payload.getEmail();
        if (sub == null || email == null || !Boolean.TRUE.equals(payload.getEmailVerified())) {
            throw invalid("Token de Google inválido");
        }
        Object name = payload.get("name");
        String displayName = name instanceof String s && !s.isEmpty() ? s : email.split("@")[0];
        return new GoogleIdentity(sub, email, displayName);
    }

    private static AppException unverifiable() {
        return invalid("No se pudo verificar Google Login");
    }

    private static AppException invalid(String message) {
        return new AppException(HttpStatus.UNAUTHORIZED, "INVALID_GOOGLE_TOKEN", message);
    }
}
