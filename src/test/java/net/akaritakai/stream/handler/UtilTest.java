package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
import org.slf4j.LoggerFactory;

/**
 * Behind a trusted reverse proxy (Apache), the client is found by stepping back through X-Forwarded-For past
 * the trusted addresses.
 */
@Category(UnitTests.class)
public class UtilTest {
    private static final Util.TrustedProxies LOOPBACK = Util.TrustedProxies.DEFAULT;

    private static Util.TrustedProxies apacheTrusting(String... trusted) {
        return Util.TrustedProxies.parse(List.of(trusted), LoggerFactory.getLogger(UtilTest.class));
    }

    private static SocketAddress peer(String host) {
        return SocketAddress.inetSocketAddress(41176, host);
    }

    private static String client(SocketAddress peer, List<String> forwardedFor) {
        return client(LOOPBACK, peer, forwardedFor);
    }

    private static String client(Util.TrustedProxies proxy, SocketAddress peer, List<String> forwardedFor) {
        return Util.clientAddress(proxy, peer, forwardedFor).getHostAddress();
    }

    private static InetAddress ip(String literal) throws Exception {
        return InetAddress.getByName(literal);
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
    public void forwardedForFromAnUntrustedPeerIsIgnored() {
        assertEquals("203.0.113.5", client(peer("203.0.113.5"), List.of("1.2.3.4")));
    }

    @Test
    public void aLocalPeerWithoutForwardedForIsTheClient() {
        assertEquals("127.0.0.1", client(peer("127.0.0.1"), List.of()));
    }

    @Test
    public void aForwardedForThatIsNotAnAddressStopsAtTheLastProxy() {
        assertEquals("127.0.0.1", client(peer("127.0.0.1"), List.of("localhost")));
    }

    @Test
    public void anIpv6LocalPeerIsAProxyToo() throws Exception {
        assertEquals(ip("2001:db8::1"),
                Util.clientAddress(LOOPBACK, peer("0:0:0:0:0:0:0:1"), List.of("2001:db8::1")));
    }

    @Test
    public void severalTrustedProxiesAreSteppedPast() {
        Util.TrustedProxies proxy = apacheTrusting("127.0.0.1", "10.0.0.0/8");
        assertEquals("198.51.100.7",
                client(proxy, peer("127.0.0.1"), List.of("1.2.3.4, 198.51.100.7, 10.1.2.3")));
    }

    @Test
    public void withNoTrustedProxiesForwardedForIsNeverRead() {
        Util.TrustedProxies none = apacheTrusting();
        assertEquals("127.0.0.1", client(none, peer("127.0.0.1"), List.of("198.51.100.7")));
        assertEquals("127.0.0.1:41176", Util.describeClient(none, peer("127.0.0.1"), List.of("198.51.100.7")));
    }

    @Test
    public void theDefaultTrustsOnlyLoopback() throws Exception {
        assertTrue(LOOPBACK.trusts(ip("127.0.0.1")));
        assertTrue(LOOPBACK.trusts(ip("::1")));
        assertFalse(LOOPBACK.trusts(ip("127.0.0.2")));
        assertFalse(LOOPBACK.trusts(ip("10.0.0.1")));
    }

    @Test
    public void aRangeTrustsOnlyAddressesInside() throws Exception {
        Util.TrustedProxies proxy = apacheTrusting("173.245.48.0/20", "2400:cb00::/32");
        assertTrue(proxy.trusts(ip("173.245.48.1")));
        assertTrue(proxy.trusts(ip("173.245.63.254")));
        assertFalse(proxy.trusts(ip("173.245.64.0")));
        assertTrue(proxy.trusts(ip("2400:cb00:1::5")));
        assertFalse(proxy.trusts(ip("2400:cb01::5")));
        assertFalse(proxy.trusts(ip("127.0.0.1")));
    }

    @Test
    public void aHostnameIsLookedUpWhenConfigured() throws Exception {
        assertTrue(apacheTrusting("localhost").trusts(ip("127.0.0.1")));
    }

    @Test
    public void badEntriesAreSkipped() throws Exception {
        Util.TrustedProxies proxy = apacheTrusting("10.0.0.0/33", "*.example.com", "1.2.3.4/x", "", "192.0.2.1");
        assertTrue(proxy.trusts(ip("192.0.2.1")));
        assertFalse(proxy.trusts(ip("10.0.0.1")));
        assertFalse(proxy.trusts(ip("1.2.3.4")));
    }

    @Test
    public void aMissingListMeansLoopback() throws Exception {
        Util.TrustedProxies missing = Util.TrustedProxies.parse(null, LoggerFactory.getLogger(UtilTest.class));
        assertTrue(missing.trusts(ip("127.0.0.1")));
        assertTrue(missing.trusts(ip("::1")));
        assertFalse(missing.trusts(ip("10.0.0.1")));
    }

    @Test
    public void aProxiedClientIsDescribedWithTheProxyConnection() {
        assertEquals("198.51.100.7 (via 127.0.0.1:41176)",
                Util.describeClient(LOOPBACK, peer("127.0.0.1"), List.of("198.51.100.7")));
    }

    @Test
    public void aDirectClientIsDescribedByItsConnection() {
        assertEquals("203.0.113.5:41176", Util.describeClient(LOOPBACK, peer("203.0.113.5"), List.of()));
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
