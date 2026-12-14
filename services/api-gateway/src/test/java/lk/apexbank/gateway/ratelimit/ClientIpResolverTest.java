package lk.apexbank.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import lk.apexbank.gateway.config.GatewayProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.util.unit.DataSize;

class ClientIpResolverTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // peer | X-Forwarded-For | expected
            "203.0.113.5 | 198.51.100.1                  | 203.0.113.5",   // untrusted peer
            "10.0.1.20   | 198.51.100.1                  | 198.51.100.1",
            "10.0.1.20   | 1.2.3.4, 198.51.100.1         | 198.51.100.1",  // spoofed left entry
            "10.0.1.20   | 198.51.100.1, 10.0.2.9        | 198.51.100.1",  // two trusted hops
            "10.0.1.20   | 10.0.3.3, 10.0.2.9            | 10.0.3.3",      // all trusted
            "10.0.1.20   | 198.51.100.1, unknown         | 10.0.1.20",     // unreadable hop
            "10.0.1.20   | evil.example.com              | 10.0.1.20",     // never resolved
            "10.0.1.20   | ''                            | 10.0.1.20"})
    void believesForwardedForOnlyFromTrustedProxies(String peer, String forwarded, String expected)
            throws Exception {
        assertThat(resolve(List.of("10.0.0.0/16"), peer, forwarded)).isEqualTo(expected);
    }

    @Test
    void trustsNothingByDefault() throws Exception {
        assertThat(resolve(List.of(), "10.0.1.20", "198.51.100.1")).isEqualTo("10.0.1.20");
        assertThat(resolve(List.of(""), "10.0.1.20", "198.51.100.1")).isEqualTo("10.0.1.20");
    }

    @Test
    void handlesIpv6() throws Exception {
        assertThat(resolve(List.of("fd00::/8"), "fd00::1", "2001:db8::7"))
                .isEqualTo(InetAddress.getByName("2001:db8::7").getHostAddress());
    }

    @Test
    void matchesPrefixesExactly() throws Exception {
        CidrBlock block = CidrBlock.parse("10.0.16.0/20");

        assertThat(block.contains(InetAddress.getByName("10.0.31.255"))).isTrue();
        assertThat(block.contains(InetAddress.getByName("10.0.32.0"))).isFalse();
        assertThat(block.contains(InetAddress.getByName("::1"))).isFalse();
        assertThat(CidrBlock.parse("10.0.0.1").contains(InetAddress.getByName("10.0.0.2"))).isFalse();
    }

    @Test
    void comparesBlocksByValue() {
        CidrBlock block = CidrBlock.parse("10.0.0.0/16");

        assertThat(block).isEqualTo(CidrBlock.parse("10.0.0.0/16")).hasSameHashCodeAs(CidrBlock.parse("10.0.0.0/16"));
        assertThat(block).isNotEqualTo(CidrBlock.parse("10.0.0.0/24")).isNotEqualTo(CidrBlock.parse("10.1.0.0/16"));
        assertThat(block.toString()).contains("10.0.0.0");
    }

    @ParameterizedTest
    @ValueSource(strings = {"::", "::1", "2001:db8::7", "::ffff:10.0.0.1"})
    void readsIpv6Literals(String text) {
        assertThat(CidrBlock.literal(text)).isPresent();
    }

    /** A hop comes from a request header, so reading it must take time in proportion to its length. */
    @Test
    void refusesALongMalformedAddressQuickly() {
        String hostile = ":".repeat(100_000) + "x";

        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThat(CidrBlock.literal(hostile)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.0/33", "10.0.0.0/-1", "host.example/8", "10.0.0/8", "10.0.0.0/8/8", "300.0.0.1"})
    void failsFastOnAnInvalidBlock(String block) {
        assertThatThrownBy(() -> resolver(List.of(block))).isInstanceOf(IllegalArgumentException.class);
    }

    private static String resolve(List<String> trusted, String peer, String forwarded) throws Exception {
        return resolver(trusted).resolve(MockServerHttpRequest.get("/")
                .remoteAddress(new InetSocketAddress(InetAddress.getByName(peer), 40000))
                .header("X-Forwarded-For", forwarded)
                .build());
    }

    private static ClientIpResolver resolver(List<String> trusted) {
        return new ClientIpResolver(new GatewayProperties("http://jwks", "i", "a", trusted, List.of(),
                DataSize.ofMegabytes(1), null));
    }
}
