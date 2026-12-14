package lk.apexbank.gateway.ratelimit;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lk.apexbank.gateway.config.GatewayProperties;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;

/**
 * The address to rate-limit by. It is the peer address unless the peer is a trusted proxy (the load
 * balancer); only then is {@code X-Forwarded-For} read, from the right, skipping trusted hops. Entries
 * further left were written by the client and can be anything.
 */
@Component
public class ClientIpResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final List<CidrBlock> trusted;

    public ClientIpResolver(GatewayProperties properties) {
        this.trusted = properties.trustedProxies().stream()
                .filter(block -> !block.isBlank())
                .map(CidrBlock::parse)
                .toList();
    }

    public String resolve(ServerHttpRequest request) {
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return "unknown";
        }
        InetAddress client = remote.getAddress();
        if (isTrusted(client)) {
            List<String> hops = forwardedHops(request);
            for (int i = hops.size() - 1; i >= 0 && isTrusted(client); i--) {
                Optional<InetAddress> hop = CidrBlock.literal(hops.get(i));
                if (hop.isEmpty()) {
                    break;
                }
                client = hop.get();
            }
        }
        return client.getHostAddress();
    }

    private boolean isTrusted(InetAddress address) {
        return trusted.stream().anyMatch(block -> block.contains(address));
    }

    private static List<String> forwardedHops(ServerHttpRequest request) {
        List<String> hops = new ArrayList<>();
        for (String header : request.getHeaders().getOrEmpty(FORWARDED_FOR)) {
            for (String hop : header.split(",")) {
                hops.add(hop.strip());
            }
        }
        return hops;
    }
}
