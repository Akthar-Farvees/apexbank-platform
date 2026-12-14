package lk.apexbank.payment.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import lk.apexbank.common.money.Money;
import tools.jackson.databind.json.JsonMapper;

/**
 * SHA-256 of a request's meaning rather than its bytes: field order, spacing, the case of a UUID and
 * trailing zeros in an amount make no difference. The operation is included, so that a key used for one
 * operation can never replay the response of another.
 */
public final class RequestHash {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RequestHash() {
    }

    public static String transfer(UUID recipientCustomerId, BigDecimal amount, String currency, String note) {
        return of(TransactionType.TRANSFER, recipientCustomerId, amount(amount), currency, note);
    }

    public static String disbursement(UUID loanId, UUID customerId, BigDecimal amount, String currency) {
        return of(TransactionType.DISBURSEMENT, loanId, customerId, amount(amount), currency);
    }

    private static String amount(BigDecimal amount) {
        return Money.of(amount).toPlainString();
    }

    private static String of(Object... fields) {
        // A JSON array, so that no note can be mistaken for the fields around it.
        byte[] canonical = JSON.writeValueAsString(Arrays.asList(fields)).getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
