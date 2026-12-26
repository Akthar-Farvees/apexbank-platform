package lk.apexbank.metrics;

import java.util.Set;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.services.cloudwatch.model.MetricDatum;
import software.amazon.awssdk.services.cloudwatch.model.PutMetricDataRequest;

/**
 * The registry sends several CloudWatch metrics for one meter (count, sum, avg and max for a timer), and each one
 * costs money. This drops the ones nobody reads, and the extra dimension of the p95, which a MeterFilter cannot do.
 */
final class PublishedDatumFilter implements ExecutionInterceptor {

    static final Set<String> NAMES = Set.of(
            "jvm.memory.used.value",
            "jvm.gc.pause.count",
            "jvm.gc.pause.sum",
            "jvm.gc.pause.max",
            "jvm.threads.live.value",
            "process.cpu.usage.value",
            "http.server.requests.count",
            "http.server.requests.percentile.value");

    @Override
    public SdkRequest modifyRequest(Context.ModifyRequest context, ExecutionAttributes attributes) {
        if (context.request() instanceof PutMetricDataRequest request) {
            return request.toBuilder()
                    .metricData(request.metricData().stream()
                            .filter(datum -> NAMES.contains(datum.metricName()))
                            .map(PublishedDatumFilter::withoutPhi)
                            .toList())
                    .build();
        }
        return context.request();
    }

    /** The p95 gauge says which percentile it is in a "phi" dimension. There is only one percentile. */
    private static MetricDatum withoutPhi(MetricDatum datum) {
        return datum.toBuilder()
                .dimensions(datum.dimensions().stream()
                        .filter(dimension -> !"phi".equals(dimension.name()))
                        .toList())
                .build();
    }
}
