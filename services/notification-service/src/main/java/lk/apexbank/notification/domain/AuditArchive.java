package lk.apexbank.notification.domain;

/**
 * The append-only audit trail. Phase 1 keeps it in the database, inside the caller's transaction; Phase 5
 * moves it to S3 with Object Lock.
 */
public interface AuditArchive {

    void record(Notification notification);
}
