package lk.apexbank.common.util;

import java.util.UUID;

/** Masks personal data before it is logged. Values too short to mask safely are hidden entirely. */
public final class Masking {

    private static final String HIDDEN = "****";

    private Masking() {
    }

    /** {@code 912345678V} becomes {@code ******678V}. */
    public static String nic(String nic) {
        if (nic == null || nic.length() <= 4) {
            return HIDDEN;
        }
        return "*".repeat(nic.length() - 4) + nic.substring(nic.length() - 4);
    }

    /** {@code +94771234567} becomes {@code +9477****567}. */
    public static String phone(String phone) {
        if (phone == null || phone.length() < 12) {
            return HIDDEN;
        }
        return phone.substring(0, 5) + HIDDEN + phone.substring(phone.length() - 3);
    }

    /** Keeps only the last four characters of an identifier such as a customer or wallet ID. */
    public static String id(UUID id) {
        if (id == null) {
            return HIDDEN;
        }
        String text = id.toString();
        return HIDDEN + text.substring(text.length() - 4);
    }
}
