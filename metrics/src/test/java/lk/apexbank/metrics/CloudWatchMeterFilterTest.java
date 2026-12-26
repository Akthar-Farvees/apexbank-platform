package lk.apexbank.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.cloudwatch2.CloudWatchConfig;
import io.micrometer.cloudwatch2.CloudWatchMeterRegistry;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.cloudwatch.CloudWatchAsyncClient;
import software.amazon.awssdk.services.cloudwatch.model.MetricDatum;
import software.amazon.awssdk.services.cloudwatch.model.PutMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.PutMetricDataResponse;

class CloudWatchMeterFilterTest {

    private static final String SERVICE = "payment-service";

    @Test
    void allowsOnlyTheListedMetersWithTheServiceNameAsTag() {
        MeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(new CloudWatchMeterFilter(SERVICE));

        record(registry);
        new CloudWatchMetricsAutoConfiguration().heapUsed().bindTo(registry);

        assertThat(registry.getMeters())
                .extracting(Meter::getId)
                .filteredOn(id -> !id.getName().equals("http.server.requests.percentile"))
                .extracting(id -> id.getName() + tags(id))
                .containsExactlyInAnyOrder(
                        "jvm.memory.used[application=payment-service]",
                        "jvm.gc.pause[application=payment-service]",
                        "jvm.threads.live[application=payment-service]",
                        "process.cpu.usage[application=payment-service]",
                        "http.server.requests[application=payment-service,outcome=SUCCESS]",
                        "http.server.requests[application=payment-service,outcome=SERVER_ERROR]");
    }

    @Test
    void mergesRequestsThatDifferOnlyInDroppedTags() {
        MeterRegistry registry = new SimpleMeterRegistry();
        registry.config().meterFilter(new CloudWatchMeterFilter(SERVICE));

        record(registry);

        assertThat(registry.get("http.server.requests").tag("outcome", "SUCCESS").timer().count()).isEqualTo(2);
    }

    @Test
    void publishesOnlyTheListedCloudWatchMetrics() {
        CloudWatchAsyncClient client = mock(CloudWatchAsyncClient.class);
        when(client.putMetricData(any(PutMetricDataRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(PutMetricDataResponse.builder().build()));
        CloudWatchConfig config = key -> "cloudwatch.namespace".equals(key) ? "ApexBank" : null;
        CloudWatchMeterRegistry registry = new CloudWatchMeterRegistry(config, Clock.SYSTEM, client);
        registry.config().meterFilter(new CloudWatchMeterFilter(SERVICE));
        record(registry);
        new CloudWatchMetricsAutoConfiguration().heapUsed().bindTo(registry);

        registry.close(); // publishes once

        ArgumentCaptor<PutMetricDataRequest> requests = ArgumentCaptor.forClass(PutMetricDataRequest.class);
        verify(client, atLeastOnce()).putMetricData(requests.capture());
        List<MetricDatum> sent = new ArrayList<>();
        requests.getAllValues().forEach(request -> sent.addAll(filtered(request).metricData()));

        assertThat(sent).extracting(MetricDatum::metricName)
                .containsOnly(PublishedDatumFilter.NAMES.toArray(String[]::new));
        assertThat(sent).allSatisfy(datum -> assertThat(datum.dimensions())
                .extracting(dimension -> dimension.name())
                .containsExactlyInAnyOrderElementsOf(datum.metricName().startsWith("http.")
                        ? List.of("application", "outcome")
                        : List.of("application")));
    }

    private static PutMetricDataRequest filtered(PutMetricDataRequest request) {
        var context = mock(software.amazon.awssdk.core.interceptor.Context.ModifyRequest.class);
        when(context.request()).thenReturn(request);
        return (PutMetricDataRequest) new PublishedDatumFilter().modifyRequest(context, null);
    }

    /** What the binders and the web layer register, plus meters that must not get through. */
    private static void record(MeterRegistry registry) {
        Gauge.builder("jvm.memory.used", () -> 1).tags("area", "heap", "id", "Eden Space").register(registry);
        Gauge.builder("jvm.memory.used", () -> 1).tags("area", "nonheap", "id", "Metaspace").register(registry);
        Gauge.builder("jvm.memory.max", () -> 1).register(registry);
        Gauge.builder("jvm.threads.live", () -> 1).register(registry);
        Gauge.builder("process.cpu.usage", () -> 1).register(registry);
        Gauge.builder("system.cpu.usage", () -> 1).register(registry);
        registry.counter("logback.events", "level", "error").increment();
        Timer.builder("jvm.gc.pause").tags("action", "end of minor GC", "gc", "Copy")
                .register(registry).record(Duration.ofMillis(5));
        request(registry, "/api/v1/wallets/me", "200", "SUCCESS");
        request(registry, "/api/v1/payments", "201", "SUCCESS");
        request(registry, "/api/v1/payments", "500", "SERVER_ERROR");
        request(registry, "/actuator/health/liveness", "200", "SUCCESS");
    }

    private static void request(MeterRegistry registry, String uri, String status, String outcome) {
        Timer.builder("http.server.requests").tags("uri", uri, "status", status, "outcome", outcome)
                .register(registry).record(Duration.ofMillis(20));
    }

    private static String tags(Meter.Id id) {
        return id.getTags().stream()
                .map((Tag tag) -> tag.getKey() + "=" + tag.getValue())
                .collect(Collectors.joining(",", "[", "]"));
    }
}
