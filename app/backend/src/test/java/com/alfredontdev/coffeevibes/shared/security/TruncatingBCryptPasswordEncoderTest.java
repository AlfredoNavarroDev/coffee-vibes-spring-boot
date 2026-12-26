package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TruncatingBCryptPasswordEncoderTest {

    private static final String NODE_ADMIN123 = "$2b$10$Tf/OXc3X0A7l45jVD6CI1uRF0YGCWhZkum3iSQ8bGQcPhmnIGw35y";
    /** Node hash of 72 'a' followed by "XYZ". */
    private static final String NODE_LONG = "$2b$10$ARCphrdqS01EJXLuXw.12uT9DeOs.AdikNjC7sox.Ff448guDVmKG";

    private final TruncatingBCryptPasswordEncoder encoder = new TruncatingBCryptPasswordEncoder();

    @Test
    void readsHashesCreatedByNode() {
        assertThat(encoder.matches("admin123", NODE_ADMIN123)).isTrue();
        assertThat(encoder.matches("admin124", NODE_ADMIN123)).isFalse();
    }

    @Test
    void ignoresBytesAfterThe72ndLikeNode() {
        assertThat(encoder.matches("a".repeat(72) + "XYZ", NODE_LONG)).isTrue();
        assertThat(encoder.matches("a".repeat(72), NODE_LONG)).isTrue();
        assertThat(encoder.matches("a".repeat(71), NODE_LONG)).isFalse();
    }

    @Test
    void encodesLongAndMultibytePasswords() {
        String password = "ñ".repeat(50); // 100 UTF-8 bytes

        String hash = encoder.encode(password);

        assertThat(hash).startsWith("$2b$10$");
        assertThat(encoder.matches(password, hash)).isTrue();
    }

    @Test
    void malformedHashDoesNotMatch() {
        assertThat(encoder.matches("x", "not-a-hash")).isFalse();
        assertThat(encoder.matches("x", "$2b$broken")).isFalse();
    }
}
