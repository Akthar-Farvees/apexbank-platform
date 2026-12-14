package lk.apexbank.loan.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import lk.apexbank.common.money.Money;
import tools.jackson.databind.json.JsonMapper;

/** What the customer asked for, with the amount at scale 2. */
public record LoanApplicationCommand(BigDecimal amount, int termMonths, String purpose) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public LoanApplicationCommand {
        amount = Money.of(amount);
    }

    /** SHA-256 of the meaning of the request, not of its bytes. */
    public String requestHash() {
        // A JSON array, so that no purpose can be mistaken for the fields around it.
        byte[] canonical = JSON.writeValueAsString(List.of(amount.toPlainString(), termMonths, purpose))
                .getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Without the amount and purpose, which must not be logged. */
    @Override
    public String toString() {
        return "LoanApplicationCommand";
    }
}
