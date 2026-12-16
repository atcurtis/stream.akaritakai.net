package net.akaritakai.stream.streamer;

import io.lindstrom.m3u8.model.MediaSegment;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static net.akaritakai.stream.streamer.HlsFixtureServer.SEGMENTS;
import static org.junit.Assert.*;

@Category(UnitTests.class)
public class PrefetchMediaTest {
    private HlsFixtureServer server;
    private Vertx vertx;
    private PrefetchMedia prefetcher;

    @Before
    public void setUp() throws IOException {
        server = new HlsFixtureServer();
        vertx = Vertx.vertx();
        prefetcher = new PrefetchMedia(vertx, ConfigData.builder().port(1).proxyReadAhead(2).build(), Map.of());
    }

    @After
    public void tearDown() throws Exception {
        server.close();
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Test
    public void withoutSeekTimeFetchesTheFirstSegmentsOfEachVariant() throws Exception {
        prefetcher.prefetch(server.masterUrl(), null);

        Set<String> expected = Set.of("/media/v0/seg0.ts", "/media/v0/seg1.ts", "/media/v1/seg0.ts", "/media/v1/seg1.ts");
        assertEquals(expected, server.awaitSegments(expected));
    }

    @Test
    public void seekTimeStartsAtTheSegmentHoldingIt() throws Exception {
        prefetcher.prefetch(server.masterUrl(), Duration.ofSeconds(25));

        Set<String> expected = Set.of("/media/v0/seg2.ts", "/media/v0/seg3.ts", "/media/v1/seg2.ts", "/media/v1/seg3.ts");
        assertEquals(expected, server.awaitSegments(expected));
    }

    @Test
    public void playlistsAreLoadedBeforePrefetchReturns() {
        prefetcher.prefetch(server.masterUrl(), null);

        assertTrue(server.requested().containsAll(
                Set.of("/media/master.m3u8", "/media/v0/index.m3u8", "/media/v1/index.m3u8")));
    }

    @Test
    public void aMissingPlaylistIsReportedToTheCaller() {
        String missing = server.masterUrl().replace("master.m3u8", "nope.m3u8");

        RuntimeException e = assertThrows(RuntimeException.class, () -> prefetcher.prefetch(missing, null));
        assertTrue("should name the status: " + e.getMessage(), e.getMessage().contains("404"));
    }

    /** On a busy machine, a response can be complete before the thread that asked for it gets any further. */
    @Test
    public void aResponseThatArrivesBeforeTheCallerGoesOnIsStillRead() throws Exception {
        HttpClient client = slowCaller(HttpClient.class, vertx.createHttpClient());
        prefetcher = new PrefetchMedia(vertx, ConfigData.builder().port(1).proxyReadAhead(1).build(), Map.of(),
                client, client);

        prefetcher.prefetch(server.masterUrl(), null);

        Set<String> expected = Set.of("/media/v0/seg0.ts", "/media/v1/seg0.ts");
        assertEquals(expected, server.awaitSegments(expected));
    }

    /** Wraps target so that the calling thread stalls after each step it adds to one of its futures. */
    private static <T> T slowCaller(Class<T> type, T target) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (!(result instanceof Future<?> future)) {
                return result;
            }
            if (target instanceof Future<?>) {
                Thread.sleep(100);
                return result;
            }
            return slowCaller(Future.class, future);
        }));
    }

    private static List<MediaSegment> tenSecondSegments(int n) {
        return IntStream.range(0, n)
                .mapToObj(i -> MediaSegment.builder().uri("seg" + i + ".ts").duration(10.0).build()).toList();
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
