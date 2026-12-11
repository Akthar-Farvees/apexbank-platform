package lk.apexbank.common.error;

/** One entry of {@code fieldErrors}. The rejected value is deliberately not included. */
public record FieldViolation(String field, String message) {
}
