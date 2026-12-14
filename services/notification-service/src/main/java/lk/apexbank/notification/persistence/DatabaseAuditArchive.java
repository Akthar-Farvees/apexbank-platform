package lk.apexbank.notification.persistence;

import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import lk.apexbank.notification.domain.AuditArchive;
import lk.apexbank.notification.domain.Notification;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Inserts into {@code audit_record}, which the database makes append-only. */
@Component
public class DatabaseAuditArchive implements AuditArchive {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public DatabaseAuditArchive(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void record(Notification notification) {
        String payload = json.writeValueAsString(Map.of(
                "notificationId", notification.getId().toString(),
                "title", notification.getTitle(),
                "message", notification.getMessage()));
        jdbc.sql("""
                INSERT INTO audit_record (id, event_type, customer_id, reference_id, payload, occurred_at)
                VALUES (?, ?, ?, ?, cast(? as jsonb), ?)
                """)
                .params(UUID.randomUUID(), notification.getType().name(), notification.getCustomerId(),
                        notification.getReferenceId(), payload,
                        notification.getCreatedAt().atOffset(ZoneOffset.UTC))
                .update();
    }
}
