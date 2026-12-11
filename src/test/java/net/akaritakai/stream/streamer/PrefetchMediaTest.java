package net.akaritakai.stream.streamer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.lindstrom.m3u8.model.MediaSegment;
import io.vertx.core.Vertx;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class PrefetchMediaTest {
    private static final int SEGMENTS = 6;

    private final Set<String> requested = ConcurrentHashMap.newKeySet();
    private HttpServer server;
    private Vertx vertx;
    private PrefetchMedia prefetcher;
    private String master;

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        master = "http://127.0.0.1:" + server.getAddress().getPort() + "/media/master.m3u8";
        vertx = Vertx.vertx();
        prefetcher = new PrefetchMedia(vertx, ConfigData.builder().port(1).proxyReadAhead(2).build(), Map.of());
    }

    @After
    public void tearDown() throws Exception {
        server.stop(0);
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requested.add(path);
        String body;
        if (path.equals("/media/master.m3u8")) {
            body = "#EXTM3U\n"
                    + "#EXT-X-STREAM-INF:BANDWIDTH=1000000\nv0/index.m3u8\n"
                    + "#EXT-X-STREAM-INF:BANDWIDTH=2000000\nv1/index.m3u8\n";
        } else if (path.matches("/media/v[01]/index\\.m3u8")) {
            body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXT-X-PLAYLIST-TYPE:VOD\n"
                    + IntStream.range(0, SEGMENTS).mapToObj(i -> "#EXTINF:10.0,\nseg" + i + ".ts\n")
                    .collect(Collectors.joining())
                    + "#EXT-X-ENDLIST\n";
        } else if (path.matches("/media/v[01]/seg\\d\\.ts")) {
            body = "segment";
        } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private Set<String> segmentsRequested() {
        return requested.stream().filter(p -> p.endsWith(".ts")).collect(Collectors.toSet());
    }

    /** Waits until all of {@code expected} were requested, then a little longer, and returns what was requested. */
    private Set<String> awaitSegments(Set<String> expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!segmentsRequested().containsAll(expected) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        Thread.sleep(300);
        return segmentsRequested();
    }

    @Test
    public void withoutSeekTimeFetchesTheFirstSegmentsOfEachVariant() throws Exception {
        prefetcher.prefetch(master, null);

        Set<String> expected = Set.of("/media/v0/seg0.ts", "/media/v0/seg1.ts", "/media/v1/seg0.ts", "/media/v1/seg1.ts");
        assertEquals(expected, awaitSegments(expected));
    }

    @Test
    public void seekTimeStartsAtTheSegmentHoldingIt() throws Exception {
        prefetcher.prefetch(master, Duration.ofSeconds(25));

        Set<String> expected = Set.of("/media/v0/seg2.ts", "/media/v0/seg3.ts", "/media/v1/seg2.ts", "/media/v1/seg3.ts");
        assertEquals(expected, awaitSegments(expected));
    }

    @Test
    public void playlistsAreLoadedBeforePrefetchReturns() {
        prefetcher.prefetch(master, null);

        assertTrue(requested.containsAll(Set.of("/media/master.m3u8", "/media/v0/index.m3u8", "/media/v1/index.m3u8")));
    }

    @Test
    public void aMissingPlaylistIsReportedToTheCaller() {
        String missing = master.replace("master.m3u8", "nope.m3u8");

        RuntimeException e = assertThrows(RuntimeException.class, () -> prefetcher.prefetch(missing, null));
        assertTrue("should name the status: " + e.getMessage(), e.getMessage().contains("404"));
    }

    private static List<MediaSegment> tenSecondSegments(int n) {
        return IntStream.range(0, n).mapToObj(i -> MediaSegment.builder().uri("seg" + i + ".ts").duration(10.0).build()).toList();
    }

    @Test
    public void firstSegmentAtFindsTheSegmentHoldingTheSeekTime() {
        List<MediaSegment> segments = tenSecondSegments(SEGMENTS);

        assertEquals(0, PrefetchMedia.firstSegmentAt(segments, null));
        assertEquals(0, PrefetchMedia.firstSegmentAt(segments, Duration.ZERO));
        assertEquals(0, PrefetchMedia.firstSegmentAt(segments, Duration.ofMillis(9_999)));
        assertEquals(1, PrefetchMedia.firstSegmentAt(segments, Duration.ofSeconds(10)));
        assertEquals(5, PrefetchMedia.firstSegmentAt(segments, Duration.ofSeconds(59)));
        assertEquals("past the end", SEGMENTS, PrefetchMedia.firstSegmentAt(segments, Duration.ofSeconds(60)));
    }
}
