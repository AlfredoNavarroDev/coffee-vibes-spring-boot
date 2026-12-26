package com.alfredontdev.coffeevibes.shared.security;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * BCrypt only uses the first 72 bytes. Node's bcrypt (Express) silently truncates, while Spring's
 * encoder rejects longer input, so truncate here to keep existing hashes and passwords working.
 */
public class TruncatingBCryptPasswordEncoder implements PasswordEncoder {

    private static final int MAX_BYTES = 72;

    @Override
    public String encode(CharSequence rawPassword) {
        return BCrypt.hashpw(bytes(rawPassword), BCrypt.gensalt("$2b", 10));
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (encodedPassword == null || !encodedPassword.startsWith("$2")) {
            return false;
        }
        try {
            return BCrypt.checkpw(bytes(rawPassword), encodedPassword);
        } catch (IllegalArgumentException | StringIndexOutOfBoundsException e) {
            return false;
        }
    }

    private static byte[] bytes(CharSequence raw) {
        byte[] all = raw.toString().getBytes(StandardCharsets.UTF_8);
        return all.length <= MAX_BYTES ? all : Arrays.copyOf(all, MAX_BYTES);
    }
}
