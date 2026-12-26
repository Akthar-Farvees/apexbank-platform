package lk.apexbank.metrics;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import java.util.Set;

/**
 * Lets through only the meters that are worth their price as CloudWatch custom metrics, and replaces their tags
 * with the service name. HTTP requests also keep {@code outcome}, to tell errors from successes.
 *
 * <p>An accepted meter is one that {@link #map} has rewritten, so it has the {@code application} tag.
 */
final class CloudWatchMeterFilter implements MeterFilter {

    static final String APPLICATION = "application";
    static final String HEAP_USED = "jvm.memory.used";
    static final String HTTP_REQUESTS = "http.server.requests";
    /** Made by the registry from the request timer. It skips {@link #map}, and has the timer's tags plus "phi". */
    private static final String HTTP_PERCENTILE = HTTP_REQUESTS + ".percentile";

    private static final Set<String> NAMES = Set.of(HEAP_USED, "jvm.gc.pause", "jvm.threads.live",
            "process.cpu.usage", HTTP_REQUESTS, HTTP_PERCENTILE);

    private final String application;

    CloudWatchMeterFilter(String application) {
        this.application = application;
    }

    @Override
    public Meter.Id map(Meter.Id id) {
        if (!NAMES.contains(id.getName()) || isPerMemoryPool(id) || isActuatorRequest(id)) {
            return id;
        }
        Tags tags = Tags.of(APPLICATION, application);
        String outcome = id.getTag("outcome");
        if (outcome != null) {
            tags = tags.and(Tag.of("outcome", outcome));
        }
        return id.replaceTags(tags);
    }

    @Override
    public MeterFilterReply accept(Meter.Id id) {
        boolean allowed = NAMES.contains(id.getName()) && id.getTag(APPLICATION) != null;
        return allowed ? MeterFilterReply.NEUTRAL : MeterFilterReply.DENY;
    }

    @Override
    public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
        if (!HTTP_REQUESTS.equals(id.getName())) {
            return config;
        }
        return DistributionStatisticConfig.builder().percentiles(0.95).build().merge(config);
    }

    /** The JVM binder's own memory gauges, one per pool. They cannot be merged, so HeapUsed replaces them. */
    private static boolean isPerMemoryPool(Meter.Id id) {
        return HEAP_USED.equals(id.getName()) && id.getTag("id") != null;
    }

    /** Health checks would swamp the request count and hide the latency of real requests. */
    private static boolean isActuatorRequest(Meter.Id id) {
        String uri = id.getTag("uri");
        return uri != null && uri.startsWith("/actuator");
    }
}
