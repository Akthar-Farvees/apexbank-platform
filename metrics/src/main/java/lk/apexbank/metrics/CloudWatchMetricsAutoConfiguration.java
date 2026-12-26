package lk.apexbank.metrics;

import io.awspring.cloud.autoconfigure.metrics.CloudWatchAsyncClientCustomizer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.BaseUnits;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.config.MeterFilter;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** Active only where a CloudWatch namespace is set, which is the aws profile (application-aws.yml). */
@AutoConfiguration
@ConditionalOnProperty(prefix = "management.cloudwatch.metrics.export", name = "namespace")
public class CloudWatchMetricsAutoConfiguration {

    @Bean
    MeterFilter cloudWatchMeterFilter(@Value("${spring.application.name}") String application) {
        return new CloudWatchMeterFilter(application);
    }

    @Bean
    MeterBinder heapUsed() {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        return registry -> Gauge
                .builder(CloudWatchMeterFilter.HEAP_USED, memory, bean -> bean.getHeapMemoryUsage().getUsed())
                .baseUnit(BaseUnits.BYTES)
                .register(registry);
    }

    @Bean
    CloudWatchAsyncClientCustomizer publishedDatumCustomizer() {
        return client -> client.overrideConfiguration(client.overrideConfiguration().toBuilder()
                .addExecutionInterceptor(new PublishedDatumFilter())
                .build());
    }
}
