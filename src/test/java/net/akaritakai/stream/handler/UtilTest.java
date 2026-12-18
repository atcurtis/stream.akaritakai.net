package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.net.SocketAddress;
import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Behind a local proxy (Apache), the client is the address the proxy appended to X-Forwarded-For. */
@Category(UnitTests.class)
public class UtilTest {
    private static SocketAddress peer(String host) {
        return SocketAddress.inetSocketAddress(41176, host);
    }

    private static String client(SocketAddress peer, List<String> forwardedFor) {
        return Util.clientAddress(peer, forwardedFor).getHostAddress();
    }

    @Test
    public void aDirectPeerIsTheClient() {
        assertEquals("203.0.113.5", client(peer("203.0.113.5"), List.of()));
    }

    @Test
    public void aLocalPeerWithForwardedForIsAProxy() {
        assertEquals("198.51.100.7", client(peer("127.0.0.1"), List.of("198.51.100.7")));
    }

    @Test
    public void anEntryTheClientSentBeforeTheProxysIsIgnored() {
        assertEquals("198.51.100.7", client(peer("127.0.0.1"), List.of("1.2.3.4, 198.51.100.7")));
    }

    @Test
    public void theLastOfSeveralHeaderLinesIsUsed() {
        assertEquals("198.51.100.7", client(peer("127.0.0.1"), List.of("1.2.3.4", "198.51.100.7")));
    }

    @Test
    public void forwardedForFromARemotePeerIsIgnored() {
        assertEquals("203.0.113.5", client(peer("203.0.113.5"), List.of("1.2.3.4")));
    }

    @Test
    public void aLocalPeerWithoutForwardedForIsTheClient() {
        assertEquals("127.0.0.1", client(peer("127.0.0.1"), List.of()));
    }

    @Test
    public void aForwardedForThatIsNotAnAddressFallsBackToThePeer() {
        assertEquals("127.0.0.1", client(peer("127.0.0.1"), List.of("localhost")));
    }

    @Test
    public void anIpv6LocalPeerIsAProxyToo() throws Exception {
        assertEquals(InetAddress.getByName("2001:db8::1"),
                Util.clientAddress(peer("0:0:0:0:0:0:0:1"), List.of("2001:db8::1")));
    }

    @Test
    public void aProxiedClientIsDescribedWithTheProxyConnection() {
        assertEquals("198.51.100.7 (via 127.0.0.1:41176)",
                Util.describeClient(peer("127.0.0.1"), List.of("198.51.100.7")));
    }

    @Test
    public void aDirectClientIsDescribedByItsConnection() {
        assertEquals("203.0.113.5:41176", Util.describeClient(peer("203.0.113.5"), List.of()));
    }

    @Test
    public void aRequestThroughALocalProxyReportsTheForwardedClient() throws Exception {
        Vertx vertx = Vertx.vertx();
        try {
            HttpClient httpClient = vertx.createHttpClient();
            HttpServer server = vertx.createHttpServer()
                    .requestHandler(request -> request.response().end(
                            Util.getIpAddressFromRequest(request).getHostAddress()))
                    .listen(0, "127.0.0.1")
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            String body = httpClient
                    .request(HttpMethod.GET, server.actualPort(), "127.0.0.1", "/")
                    .compose(request -> request.putHeader("X-Forwarded-For", "1.2.3.4, 198.51.100.7").send())
                    .compose(response -> response.body())
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS)
                    .toString();
            assertEquals("198.51.100.7", body);
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }
}
