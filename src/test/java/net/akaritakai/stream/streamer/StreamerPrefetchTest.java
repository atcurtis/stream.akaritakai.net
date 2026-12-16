package net.akaritakai.stream.streamer;

import io.vertx.core.Vertx;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import javax.management.MBeanServer;
import javax.management.StandardMBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;
import static org.junit.Assert.*;

@Category(UnitTests.class)
public class StreamerPrefetchTest {

    /** The streamer tells the schedule manager about state changes; this one ignores them. */
    @BeforeClass
    public static void registerScheduleManager() throws Exception {
        ScheduleManagerMBean ignoring = (ScheduleManagerMBean) Proxy.newProxyInstance(
                ScheduleManagerMBean.class.getClassLoader(), new Class<?>[]{ScheduleManagerMBean.class},
                (proxy, method, args) -> null);
        platform().registerMBean(new StandardMBean(ignoring, ScheduleManagerMBean.class), scheduleManagerName);
    }

    @AfterClass
    public static void unregisterScheduleManager() throws Exception {
        platform().unregisterMBean(scheduleManagerName);
    }

    private static MBeanServer platform() {
        return ManagementFactory.getPlatformMBeanServer();
    }

    private HlsFixtureServer server;
    private Vertx vertx;
    private Path mediaRoot;
    private Streamer streamer;

    @Before
    public void setUp() throws Exception {
        server = new HlsFixtureServer();
        vertx = Vertx.vertx();
        mediaRoot = Files.createTempDirectory("prefetch-media");
        writeMetadata("clip", server.masterUrl());
        writeMetadata("elsewhere", "http://127.0.0.1:1/never/master.m3u8");
        streamer = new Streamer(vertx, ConfigData.builder()
                .development(true).mediaRootDir(mediaRoot.toString()).port(1).proxyReadAhead(1).build());
    }

    private void writeMetadata(String name, String playlist) throws Exception {
        Files.createDirectories(mediaRoot.resolve(name));
        Files.writeString(mediaRoot.resolve(name).resolve("metadata.json"),
                "{\"name\":\"" + name + "\",\"playlist\":\"" + playlist + "\",\"live\":false,\"duration\":60000}");
    }

    @After
    public void tearDown() throws Exception {
        server.close();
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        try (Stream<Path> paths = Files.walk(mediaRoot)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    public void prefetchStreamSeedsTheSegmentsAtTheSeekTime() throws Exception {
        streamer.prefetchStream(StreamPrefetchRequest.builder().name("clip").seekTime(Duration.ofSeconds(25)).build());

        Set<String> expected = Set.of("/media/v0/seg2.ts", "/media/v1/seg2.ts");
        assertEquals(expected, server.awaitSegments(expected));
    }

    @Test
    public void prefetchStreamWorksWhileAnotherStreamIsPlaying() throws Exception {
        streamer.startStream(StreamStartRequest.builder().name("elsewhere").build());

        streamer.prefetchStream(StreamPrefetchRequest.builder().name("clip").build());

        Set<String> expected = Set.of("/media/v0/seg0.ts", "/media/v1/seg0.ts");
        assertEquals(expected, server.awaitSegments(expected));
        assertEquals("elsewhere", streamer.getCurrentMediaName());
    }

    @Test
    public void startStreamNoLongerPrefetches() throws Exception {
        streamer.startStream(StreamStartRequest.builder().name("clip").build());

        Thread.sleep(300);
        assertEquals(Set.of(), server.requested());
    }

    @Test
    public void prefetchingUnknownMediaFails() {
        assertThrows(RuntimeException.class,
                () -> streamer.prefetchStream(StreamPrefetchRequest.builder().name("missing").build()));
    }
}
