package com.alfredontdev.coffeevibes.auth.google;

public interface GoogleTokenVerifier {
    GoogleIdentity verify(String credential);
}
