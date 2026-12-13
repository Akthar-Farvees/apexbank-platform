package lk.apexbank.identity.api.dto;

/** PostgreSQL cannot store NUL, and line breaks would forge log lines. */
final class Patterns {

    static final String NO_CONTROL_CHARACTERS = "^\\P{Cc}*$";
    static final String NO_CONTROL_MESSAGE = "must not contain control characters";

    private Patterns() {
    }
}
