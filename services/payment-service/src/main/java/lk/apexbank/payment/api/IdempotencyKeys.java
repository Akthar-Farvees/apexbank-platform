package lk.apexbank.payment.api;

import lk.apexbank.common.error.BadRequestException;

/**
 * The {@code Idempotency-Key} header. A missing one is answered by the common advice; its length is checked
 * here rather than by annotation, which would change how errors in the body are reported.
 */
final class IdempotencyKeys {

    static final String HEADER = "Idempotency-Key";

    private IdempotencyKeys() {
    }

    static String require(String key) {
        if (key.isBlank() || key.length() > 100) {
            throw new BadRequestException(HEADER + " must be 1 to 100 characters");
        }
        return key;
    }
}
