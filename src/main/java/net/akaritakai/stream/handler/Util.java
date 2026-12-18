package net.akaritakai.stream.handler;

import io.netty.util.NetUtil;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class Util {
    private Util() {
    }

    private static final Logger LOG = LoggerFactory.getLogger(Util.class);

    public static InetAddress ANY;

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    /** Null until the config sets it; {@link TrustedProxies#DEFAULT} until then. */
    private static volatile TrustedProxies trustedProxies;

    private static TrustedProxies trustedProxies() {
        TrustedProxies configured = trustedProxies;
        return configured != null ? configured : TrustedProxies.DEFAULT;
    }

    /** Sets the proxies whose X-Forwarded-For is followed: the config's {@code trustedProxies}. */
    public static void setTrustedProxies(List<String> entries) {
        trustedProxies = TrustedProxies.parse(entries, LOG);
    }

    /**
     * The client's address. While the connection's address is a trusted proxy, the client is the address before it
     * in X-Forwarded-For: a proxy appends the address it saw, after anything the client sent itself. Null if no
     * address can be read.
     */
    public static InetAddress getIpAddressFromRequest(HttpServerRequest request) {
        return clientAddress(trustedProxies(), request.remoteAddress(), request.headers().getAll(X_FORWARDED_FOR));
    }

    /** The client for logs: its address, followed by the proxy connection when there is one. */
    public static String describeClient(HttpServerRequest request) {
        return describeClient(trustedProxies(), request.remoteAddress(), request.headers().getAll(X_FORWARDED_FOR));
    }

    static InetAddress clientAddress(TrustedProxies proxies, SocketAddress peer, List<String> forwardedFor) {
        InetAddress address = peer == null ? null : parseLiteral(peer.host());
        List<String> entries = new ArrayList<>();
        for (String line : forwardedFor) {
            for (String entry : line.split(",")) {
                entries.add(entry.trim());
            }
        }
        for (int i = entries.size() - 1; address != null && i >= 0 && proxies.trusts(address); i--) {
            InetAddress previous = parseLiteral(entries.get(i));
            if (previous == null) {
                break;
            }
            address = previous;
        }
        return address;
    }

    static String describeClient(TrustedProxies proxies, SocketAddress peer, List<String> forwardedFor) {
        InetAddress client = clientAddress(proxies, peer, forwardedFor);
        if (client == null || client.equals(parseLiteral(peer.host()))) {
            return String.valueOf(peer);
        }
        return client.getHostAddress() + " (via " + peer + ")";
    }

    /** Parses an address literal; never looks a name up. */
    private static InetAddress parseLiteral(String literal) {
        byte[] bytes = NetUtil.createByteArrayFromIpAddressString(literal);
        try {
            return bytes == null ? null : InetAddress.getByAddress(bytes);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    /** The addresses of trusted reverse proxies: single addresses and ranges. */
    public static final class TrustedProxies {
        private static final List<String> LOOPBACK = List.of("127.0.0.1", "::1");
        private static final Pattern HOSTNAME = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?"
                + "(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*");

        /** The proxies trusted when the config has no list: Apache on this machine. */
        public static final TrustedProxies DEFAULT = parse(null, LoggerFactory.getLogger(Util.class));

        private record Range(byte[] prefix, int bits) {
            boolean contains(byte[] address) {
                if (address.length != prefix.length) {
                    return false;
                }
                for (int bit = 0; bit < bits; bit += 8) {
                    int mask = 0xff << (8 - Math.min(8, bits - bit)) & 0xff;
                    if ((address[bit / 8] & mask) != (prefix[bit / 8] & mask)) {
                        return false;
                    }
                }
                return true;
            }
        }

        private final List<Range> ranges;

        private TrustedProxies(List<Range> ranges) {
            this.ranges = List.copyOf(ranges);
        }

        /**
         * Each entry is an address, a range such as {@code 10.0.0.0/8}, or a hostname, which is looked up now.
         * Entries that are none of these are skipped with a warning. Null means 127.0.0.1 and ::1.
         */
        static TrustedProxies parse(List<String> entries, Logger log) {
            List<Range> ranges = new ArrayList<>();
            for (String raw : entries == null ? LOOPBACK : entries) {
                String entry = raw == null ? "" : raw.trim();
                try {
                    int slash = entry.indexOf('/');
                    InetAddress address = parseLiteral(slash < 0 ? entry : entry.substring(0, slash));
                    if (address != null) {
                        byte[] bytes = address.getAddress();
                        int bits = slash < 0 ? bytes.length * 8 : Integer.parseInt(entry.substring(slash + 1));
                        if (bits < 0 || bits > bytes.length * 8) {
                            throw new IllegalArgumentException("the range's size must be 0 to " + bytes.length * 8);
                        }
                        ranges.add(new Range(bytes, bits));
                    } else if (slash < 0 && HOSTNAME.matcher(entry).matches()) {
                        for (InetAddress resolved : InetAddress.getAllByName(entry)) {
                            ranges.add(new Range(resolved.getAddress(), resolved.getAddress().length * 8));
                        }
                    } else {
                        throw new IllegalArgumentException("not an address, a range or a hostname");
                    }
                } catch (NumberFormatException e) {
                    log.warn("Ignoring trustedProxies entry \"{}\": the range's size isn't a number", entry);
                } catch (IllegalArgumentException e) {
                    log.warn("Ignoring trustedProxies entry \"{}\": {}", entry, e.getMessage());
                } catch (UnknownHostException e) {
                    log.warn("Ignoring trustedProxies entry \"{}\": the name doesn't resolve", entry);
                }
            }
            return new TrustedProxies(ranges);
        }

        boolean trusts(InetAddress address) {
            byte[] bytes = address.getAddress();
            return ranges.stream().anyMatch(range -> range.contains(bytes));
        }
    }

    static {
        try {
            ANY = InetAddress.getByAddress(new byte[] {0,0,0,0});
        } catch (UnknownHostException e) {
            throw new Error(e);
        }
    }
}
