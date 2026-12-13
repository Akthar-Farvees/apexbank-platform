package lk.apexbank.identity.domain;

import java.util.Locale;

/** Emails are stored and looked up in lower case. */
final class EmailAddresses {

    private EmailAddresses() {
    }

    static String normalize(String email) {
        return email.toLowerCase(Locale.ROOT);
    }
}
