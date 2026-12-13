package lk.apexbank.identity.domain;

import java.nio.charset.StandardCharsets;

/** BCrypt reads only the first 72 bytes of its input, so longer secrets must be refused. */
public final class PasswordLimits {

    public static final int MAX_BYTES = 72;
    public static final int MIN_CHARACTERS = 10;

    private PasswordLimits() {
    }

    public static boolean fitsBcrypt(CharSequence secret) {
        return secret.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }
}
