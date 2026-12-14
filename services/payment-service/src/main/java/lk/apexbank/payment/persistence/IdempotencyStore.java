package lk.apexbank.payment.persistence;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.ErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** {@code idempotency_record}, always written in the same transaction as the ledger change. */
@Component
public class IdempotencyStore {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public IdempotencyStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Takes the key for this request. If another transaction holds it, waits for that one to end.
     *
     * @return empty when the key is now ours, otherwise the response stored under it
     * @throws BusinessRuleException {@code IDEMPOTENCY_KEY_REUSED} if it was used for another request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public <T> Optional<T> claim(String key, UUID callerId, String requestHash, Class<T> responseType) {
        int claimed = jdbc.sql("""
                INSERT INTO idempotency_record (idempotency_key, caller_id, request_hash, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (idempotency_key, caller_id) DO NOTHING
                """)
                .params(key, callerId, requestHash, Instant.now().atOffset(ZoneOffset.UTC))
                .update();
        if (claimed == 1) {
            return Optional.empty();
        }
        Stored stored = jdbc.sql("""
                SELECT request_hash, response_body FROM idempotency_record
                WHERE idempotency_key = ? AND caller_id = ?
                """)
                .params(key, callerId)
                .query((row, n) -> new Stored(row.getString(1), row.getString(2)))
                .single();
        if (!stored.requestHash().equals(requestHash)) {
            throw new BusinessRuleException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was used for a different request");
        }
        return Optional.of(json.readValue(stored.responseBody(), responseType));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(String key, UUID callerId, int status, Object response) {
        jdbc.sql("""
                UPDATE idempotency_record SET response_status = ?, response_body = ?
                WHERE idempotency_key = ? AND caller_id = ?
                """)
                .params(status, json.writeValueAsString(response), key, callerId)
                .update();
    }

    private record Stored(String requestHash, String responseBody) {
    }
}
