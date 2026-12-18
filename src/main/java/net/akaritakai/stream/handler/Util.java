package net.akaritakai.stream.handler;

import io.netty.util.NetUtil;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

public final class Util {
    private Util() {
    }

    public static InetAddress ANY;

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    /**
     * The client's address. When the connection comes from this machine, it is from a local proxy (Apache), and
     * the client is the last address in X-Forwarded-For: the proxy appends the address it saw, after anything the
     * client sent itself. Null if no address can be read.
     */
    public static InetAddress getIpAddressFromRequest(HttpServerRequest request) {
        return clientAddress(request.remoteAddress(), request.headers().getAll(X_FORWARDED_FOR));
    }

    /** The client for logs: its address, followed by the proxy connection when there is one. */
    public static String describeClient(HttpServerRequest request) {
        return describeClient(request.remoteAddress(), request.headers().getAll(X_FORWARDED_FOR));
    }

    static InetAddress clientAddress(SocketAddress peer, List<String> forwardedFor) {
        InetAddress peerAddress = peer == null ? null : parse(peer.host());
        if (peerAddress == null || !peerAddress.isLoopbackAddress() || forwardedFor.isEmpty()) {
            return peerAddress;
        }
        String[] entries = forwardedFor.get(forwardedFor.size() - 1).split(",");
        InetAddress forwarded = parse(entries[entries.length - 1].trim());
        return forwarded != null ? forwarded : peerAddress;
    }

    static String describeClient(SocketAddress peer, List<String> forwardedFor) {
        InetAddress client = clientAddress(peer, forwardedFor);
        if (client == null || client.equals(parse(peer.host()))) {
            return String.valueOf(peer);
        }
        return client.getHostAddress() + " (via " + peer + ")";
    }

    /** Parses an address literal; never looks a name up. */
    private static InetAddress parse(String literal) {
        byte[] bytes = NetUtil.createByteArrayFromIpAddressString(literal);
        try {
            return bytes == null ? null : InetAddress.getByAddress(bytes);
        } catch (UnknownHostException e) {
            return null;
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
