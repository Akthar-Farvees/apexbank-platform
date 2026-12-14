package lk.apexbank.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class CorsConfigTest {

    @Test
    void allowsNoOriginByDefault() {
        assertThat(CorsConfig.configuration(properties(List.of(""))).checkOrigin("https://a.example")).isNull();
    }

    @Test
    void refusesWildcards() {
        assertThatThrownBy(() -> CorsConfig.configuration(properties(List.of("*"))))
                .isInstanceOf(IllegalStateException.class);
    }

    private static GatewayProperties properties(List<String> origins) {
        return new GatewayProperties("http://jwks", "i", "a", List.of(), origins, DataSize.ofMegabytes(1), null);
    }
}
