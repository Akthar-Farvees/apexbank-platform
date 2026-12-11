package lk.apexbank.common.security;

/** Rules about the JWT {@code sub} claim. */
public final class Subjects {

    public static final String SERVICE_PREFIX = "svc:";

    private Subjects() {
    }

    public static boolean isService(String subject) {
        return subject != null && subject.startsWith(SERVICE_PREFIX);
    }
}
