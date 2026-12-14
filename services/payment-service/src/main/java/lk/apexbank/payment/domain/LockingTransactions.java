package lk.apexbank.payment.domain;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Set;
import java.util.function.Supplier;
import lk.apexbank.common.error.ConflictException;
import lk.apexbank.payment.config.PaymentProperties;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** A transaction that never waits long for a lock, and answers 409 when it cannot get one. */
@Component
public class LockingTransactions {

    /** PostgreSQL: lock_not_available, deadlock_detected, serialization_failure. */
    private static final Set<String> LOCK_FAILURES = Set.of("55P03", "40P01", "40001");

    private final TransactionTemplate transactions;
    private final JdbcClient jdbc;
    private final Duration lockTimeout;

    public LockingTransactions(PlatformTransactionManager transactionManager, JdbcClient jdbc,
            PaymentProperties properties) {
        this.transactions = new TransactionTemplate(transactionManager);
        this.jdbc = jdbc;
        this.lockTimeout = properties.lockTimeout();
    }

    public <T> T execute(Supplier<T> work) {
        try {
            return transactions.execute(status -> {
                // For this transaction only, so the pooled connection is returned unchanged.
                jdbc.sql("SELECT set_config('lock_timeout', ?, true)")
                        .param(lockTimeout.toMillis() + "ms")
                        .query(String.class)
                        .single();
                return work.get();
            });
        } catch (RuntimeException ex) {
            if (isLockFailure(ex)) {
                throw new ConflictException("The wallet is busy; retry with the same Idempotency-Key");
            }
            throw ex;
        }
    }

    private static boolean isLockFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockingFailureException
                    || cause instanceof SQLException sql && LOCK_FAILURES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
