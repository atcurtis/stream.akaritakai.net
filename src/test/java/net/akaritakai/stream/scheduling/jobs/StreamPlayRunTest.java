package net.akaritakai.stream.scheduling.jobs;

import io.vertx.core.Vertx;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.models.stream.request.StreamResumeRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.streamer.Streamer;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;

import javax.management.StandardMBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;
import static org.junit.Assert.*;

/** How long StreamPlay runs, when a film's folder and its title differ. */
@Category(UnitTests.class)
public class StreamPlayRunTest {
    /** The streamer tells the schedule manager about state changes; this one ignores them. */
    @BeforeClass
    public static void registerScheduleManager() throws Exception {
        ScheduleManagerMBean ignoring = (ScheduleManagerMBean) Proxy.newProxyInstance(
                ScheduleManagerMBean.class.getClassLoader(), new Class<?>[]{ScheduleManagerMBean.class},
                (proxy, method, args) -> null);
        ManagementFactory.getPlatformMBeanServer()
                .registerMBean(new StandardMBean(ignoring, ScheduleManagerMBean.class), scheduleManagerName);
    }

    @AfterClass
    public static void unregisterScheduleManager() throws Exception {
        ManagementFactory.getPlatformMBeanServer().unregisterMBean(scheduleManagerName);
    }

    @Rule
    public TemporaryFolder media = new TemporaryFolder();

    private Vertx vertx;
    private Streamer streamer;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        film("holiday-film", 60_000);
        film("short-film", 700);
        film("other-film", 60_000);
        streamer = new Streamer(vertx, ConfigData.builder().mediaRootDir(media.getRoot().toString()).build());
    }

    private void film(String folder, int duration) throws Exception {
        Path dir = media.newFolder(folder).toPath();
        Files.writeString(dir.resolve("metadata.json"),
                "{\"name\":\"The Same Title\",\"playlist\":\"p.m3u8\",\"live\":false,\"duration\":" + duration + "}");
    }

    @After
    public void tearDown() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Test
    public void runsUntilTheFilmEnds() throws Exception {
        CompletableFuture<Void> run = play(new StreamPlayJob(), "short-film");
        assertStillRunning(run);
        run.get(10, TimeUnit.SECONDS);
        assertEquals("OFFLINE", streamer.getStatus());
    }

    @Test
    public void keepsRunningWhileTheFilmIsPausedAndResumed() throws Exception {
        CompletableFuture<Void> run = play(new StreamPlayJob(), "holiday-film");
        assertStillRunning(run);
        streamer.pauseStream();
        assertStillRunning(run);
        streamer.resumeStream(StreamResumeRequest.builder().build());
        assertStillRunning(run);
        streamer.stopStream();
        run.get(10, TimeUnit.SECONDS);
    }

    @Test
    public void leavesANewShowingOfTheSameFilmAlone() throws Exception {
        // Added before the job's own listener, so the film is on again by the time the job hears that it stopped
        AtomicBoolean repeated = new AtomicBoolean();
        streamer.addNotificationListener((notification, handback) -> {
            if (streamer.getStatus().equals("OFFLINE") && repeated.compareAndSet(false, true)) {
                streamer.startStream(StreamStartRequest.builder().name("holiday-film").build());
            }
        }, null, null);
        CompletableFuture<Void> run = play(new StreamPlayJob(), "holiday-film");
        assertStillRunning(run);
        streamer.stopStream();
        run.get(10, TimeUnit.SECONDS);
        assertEquals("ONLINE", streamer.getStatus());
    }

    @Test
    public void interruptingItStopsTheFilm() throws Exception {
        StreamPlayJob job = new StreamPlayJob();
        CompletableFuture<Void> run = play(job, "holiday-film");
        assertStillRunning(run);
        job.interrupt();
        run.get(10, TimeUnit.SECONDS);
        assertEquals("OFFLINE", streamer.getStatus());
    }

    @Test
    public void viewersArentToldTheFoldersName() throws Exception {
        CompletableFuture<Void> run = play(new StreamPlayJob(), "holiday-film");
        assertStillRunning(run);
        assertFalse(streamer.getState(), streamer.getState().contains("holiday-film"));
        streamer.stopStream();
        run.get(10, TimeUnit.SECONDS);
    }

    /** Runs the job in another thread, as the scheduler does. */
    private CompletableFuture<Void> play(StreamPlayJob job, String folder) {
        JobDataMap data = new JobDataMap(Map.of("streamName", folder));
        JobExecutionContext context = (JobExecutionContext) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{JobExecutionContext.class},
                (proxy, method, args) -> method.getName().equals("getMergedJobDataMap") ? data : null);
        CompletableFuture<Void> run = new CompletableFuture<>();
        Thread.startVirtualThread(() -> {
            try {
                job.execute1(context, streamer);
                run.complete(null);
            } catch (Throwable e) {
                run.completeExceptionally(e);
            }
        });
        return run;
    }

    private static void assertStillRunning(CompletableFuture<Void> run) {
        assertThrows(TimeoutException.class, () -> run.get(250, TimeUnit.MILLISECONDS));
    }
}
