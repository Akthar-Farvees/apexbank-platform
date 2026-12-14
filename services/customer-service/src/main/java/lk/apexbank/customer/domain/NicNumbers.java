package lk.apexbank.customer.domain;

import java.util.regex.Pattern;

/** Sri Lankan NIC numbers: the old form (nine digits and V or X) and the new one (twelve digits). */
public final class NicNumbers {

    public static final String PATTERN = "^([0-9]{9}[vVxX]|[0-9]{12})$";

    private static final Pattern FORMAT = Pattern.compile(PATTERN);

    private NicNumbers() {
    }

    public static boolean isValid(String nic) {
        return nic != null && FORMAT.matcher(nic).matches();
    }

    /** The trailing letter is not case-sensitive. */
    public static boolean same(String first, String second) {
        return first != null && first.equalsIgnoreCase(second);
    }
}
