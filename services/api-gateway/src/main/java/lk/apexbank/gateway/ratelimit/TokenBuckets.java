package lk.apexbank.gateway.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One in-memory bucket per key. A bucket left idle long enough to be full again is dropped, which changes
 * nothing for its owner and keeps memory bounded by recent traffic.
 */
class TokenBuckets {

    private static final class Entry {
        private final Bucket bucket;
        private volatile long lastUsedNanos;

        private Entry(Bucket bucket) {
            this.bucket = bucket;
        }
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Bandwidth limit;
    private final TimeMeter time;
    private final long idleNanos;
    private final AtomicLong nextSweep;

    TokenBuckets(Bandwidth limit, Duration idleAfter, TimeMeter time) {
        this.limit = limit;
        this.time = time;
        this.idleNanos = idleAfter.toNanos();
        this.nextSweep = new AtomicLong(time.currentTimeNanos() + idleNanos);
    }

    /** Takes one token. @return zero if allowed, otherwise the nanoseconds until a token is available */
    long tryConsume(String key) {
        long now = time.currentTimeNanos();
        sweep(now);
        Entry entry = entries.compute(key, (k, existing) -> {
            Entry current = existing != null ? existing
                    : new Entry(Bucket.builder().addLimit(limit).withCustomTimePrecision(time).build());
            current.lastUsedNanos = now;
            return current;
        });
        ConsumptionProbe probe = entry.bucket.tryConsumeAndReturnRemaining(1);
        return probe.isConsumed() ? 0 : probe.getNanosToWaitForRefill();
    }

    int size() {
        return entries.size();
    }

    private void sweep(long now) {
        long due = nextSweep.get();
        if (now >= due && nextSweep.compareAndSet(due, now + idleNanos)) {
            entries.values().removeIf(entry -> now - entry.lastUsedNanos >= idleNanos);
        }
    }
}
