package lk.apexbank.gateway.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Optional;
import java.util.regex.Pattern;

/** An IPv4 or IPv6 network such as {@code 10.0.0.0/16}. Host names are never resolved. */
record CidrBlock(InetAddress network, int prefixLength) {

    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)");
    // Nothing before the first colon can itself match a colon, so matching never backtracks over the input
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F]*:[0-9a-fA-F:.]*");

    static CidrBlock parse(String text) {
        String[] parts = text.strip().split("/", -1);
        InetAddress address = literal(parts[0]).filter(a -> parts.length <= 2)
                .orElseThrow(() -> new IllegalArgumentException("Not a CIDR block: " + text));
        int bits = address.getAddress().length * 8;
        int prefix = parts.length == 2 ? Integer.parseInt(parts[1]) : bits;
        if (prefix < 0 || prefix > bits) {
            throw new IllegalArgumentException("Invalid prefix length: " + text);
        }
        return new CidrBlock(address, prefix);
    }

    /** The address a string denotes, only if it is an IP literal. */
    static Optional<InetAddress> literal(String text) {
        if (!IPV4.matcher(text).matches() && !IPV6.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(InetAddress.getByName(text));
        } catch (UnknownHostException ex) {
            return Optional.empty();
        }
    }

    boolean contains(InetAddress address) {
        byte[] candidate = address.getAddress();
        byte[] expected = network.getAddress();
        if (candidate.length != expected.length) {
            return false;
        }
        for (int bit = 0; bit < prefixLength; bit++) {
            int mask = 0x80 >> (bit % 8);
            if ((candidate[bit / 8] & mask) != (expected[bit / 8] & mask)) {
                return false;
            }
        }
        return true;
    }
}
