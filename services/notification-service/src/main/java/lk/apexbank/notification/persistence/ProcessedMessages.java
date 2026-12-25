package lk.apexbank.notification.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class ProcessedMessages {

    private final JdbcClient jdbc;

    public ProcessedMessages(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Joins the caller's transaction. A concurrent insert of the same ID waits for it to end.
     *
     * @return false if this message was already handled
     */
    public boolean recordIfNew(String messageId) {
        return jdbc.sql("INSERT INTO processed_messages (message_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(messageId)
                .update() == 1;
    }
}
