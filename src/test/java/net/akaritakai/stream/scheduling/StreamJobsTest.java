package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.models.stream.request.StreamResumeRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import net.akaritakai.stream.scheduling.jobs.StreamPlayJob;
import net.akaritakai.stream.scheduling.jobs.StreamPrefetchJob;
import net.akaritakai.stream.scheduling.jobs.StreamStopJob;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;
import org.quartz.listeners.JobListenerSupport;
import org.quartz.impl.matchers.KeyMatcher;

import javax.management.MBeanServer;
import javax.management.NotificationBroadcasterSupport;
import javax.management.ObjectName;
import javax.management.StandardEmitterMBean;
import javax.management.StandardMBean;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class StreamJobsTest {

    /**
     * Surefire runs test methods in parallel, and every test here points the shared scheduler's
     * StreamerMBean.KEY at its own fake streamer, so they take turns.
     */
    private static final Object STREAMER_KEY_LOCK = new Object();

    /** Counts stopStream calls and records the first startStream and prefetchStream requests; nothing else is used. */
    public static class FakeStreamer extends NotificationBroadcasterSupport implements StreamerMBean {
        final AtomicInteger stops = new AtomicInteger();
        final CompletableFuture<StreamStartRequest> started = new CompletableFuture<>();
        final CompletableFuture<StreamPrefetchRequest> prefetched = new CompletableFuture<>();

        @Override public void stopStream() { stops.incrementAndGet(); }
        @Override public String getState() { return "{}"; }
        @Override public void resumeStream(StreamResumeRequest request) { }
        @Override public void pauseStream() { }
        @Override public void startStream(StreamStartRequest request) { started.complete(request); }
        @Override public void prefetchStream(StreamPrefetchRequest request) { prefetched.complete(request); }
        @Override public List<String> listStreams(String filter) { return List.of(); }
        @Override public String getStatus() { return ""; }
        @Override public boolean isLive() { return false; }
        @Override public String getCurrentPlaylist() { return null; }
        @Override public String getCurrentMediaName() { return null; }
        @Override public String getCurrentStreamName() { return null; }
        @Override public Duration getCurrentDuration() { return null; }
        @Override public Instant getCurrentStartTime() { return null; }
        @Override public Instant getCurrentEndTime() { return null; }
    }

    @Test
    public void streamStopStopsTheStreamer() throws Exception {
        synchronized (STREAMER_KEY_LOCK) {
            streamStopStopsTheStreamer0();
        }
    }

    private void streamStopStopsTheStreamer0() throws Exception {
        FakeStreamer streamer = new FakeStreamer();
        ObjectName name = new ObjectName("net.akaritakai.stream.test:type=Streamer,id=streamStop");
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        server.registerMBean(new StandardMBean(streamer, StreamerMBean.class), name);
        Scheduler scheduler = TestDatabase.scheduler();
        JobKey jobKey = JobKey.jobKey("StreamStop-test", "test");
        try {
            Utils.set(scheduler, StreamerMBean.KEY, name);
            CompletableFuture<JobExecutionException> outcome = new CompletableFuture<>();
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return "streamStopRecorder";
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    outcome.complete(jobException);
                }
            }, KeyMatcher.keyEquals(jobKey));
            scheduler.addJob(JobBuilder.newJob(StreamStopJob.class).withIdentity(jobKey).storeDurably().build(), true);
            scheduler.start();
            scheduler.triggerJob(jobKey);

            JobExecutionException failure = outcome.get(10, TimeUnit.SECONDS);
            assertNull("job failed: " + failure, failure);
            assertEquals(1, streamer.stops.get());
        } finally {
            scheduler.getListenerManager().removeJobListener("streamStopRecorder");
            server.unregisterMBean(name);
        }
    }

    @Test
    public void streamPlayStartsTheStreamFromJobData() throws Exception {
        synchronized (STREAMER_KEY_LOCK) {
            streamPlayStartsTheStreamFromJobData0();
        }
    }

    private void streamPlayStartsTheStreamFromJobData0() throws Exception {
        FakeStreamer streamer = new FakeStreamer();
        ObjectName name = new ObjectName("net.akaritakai.stream.test:type=Streamer,id=streamPlay");
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        // The job listens for state changes, so the registered bean must pass listeners to the fake.
        server.registerMBean(new StandardEmitterMBean(streamer, StreamerMBean.class, streamer), name);
        Scheduler scheduler = TestDatabase.scheduler();
        JobKey jobKey = JobKey.jobKey("StreamPlay-test", "test");
        try {
            Utils.set(scheduler, StreamerMBean.KEY, name);
            CompletableFuture<JobExecutionException> outcome = new CompletableFuture<>();
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return "streamPlayRecorder";
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    outcome.complete(jobException);
                }
            }, KeyMatcher.keyEquals(jobKey));
            scheduler.addJob(JobBuilder.newJob(StreamPlayJob.class).withIdentity(jobKey)
                    .usingJobData("streamName", "test-media")
                    .usingJobData("seekTime", "25000")
                    .usingJobData("delay", "3000")
                    .usingJobData("startAt", "1700000000000")
                    .storeDurably().build(), true);
            scheduler.start();
            scheduler.triggerJob(jobKey);

            CompletableFuture.anyOf(streamer.started, outcome).get(10, TimeUnit.SECONDS);
            if (!streamer.started.isDone()) {
                fail("job ended without starting the stream: " + outcome.join());
            }
            StreamStartRequest request = streamer.started.join();
            assertEquals("test-media", request.getName());
            assertEquals(Duration.ofSeconds(25), request.getSeekTime());
            assertEquals(Duration.ofSeconds(3), request.getDelay());
            assertEquals(Instant.ofEpochMilli(1700000000000L), request.getStartAt());

            // The job now waits for the stream to move off the media; interrupting it ends the wait.
            scheduler.interrupt(jobKey);
            JobExecutionException failure = outcome.get(10, TimeUnit.SECONDS);
            assertNull("job failed: " + failure, failure);
        } finally {
            scheduler.getListenerManager().removeJobListener("streamPlayRecorder");
            server.unregisterMBean(name);
        }
    }

    @Test
    public void streamPrefetchPrefetchesTheNamedStreamFromItsSeekTime() throws Exception {
        FakeStreamer streamer = new FakeStreamer();

        JobExecutionException failure = runJob(streamer, "streamPrefetch",
                JobBuilder.newJob(StreamPrefetchJob.class).withIdentity(JobKey.jobKey("StreamPrefetch-test", "test"))
                        .usingJobData("streamName", "clip").usingJobData("seekTime", "25000"));

        assertNull("job failed: " + failure, failure);
        StreamPrefetchRequest request = streamer.prefetched.get(1, TimeUnit.SECONDS);
        assertEquals("clip", request.getName());
        assertEquals(Duration.ofSeconds(25), request.getSeekTime());
    }

    @Test
    public void streamPrefetchReadsItsSeekTimeAsADuration() throws Exception {
        FakeStreamer streamer = new FakeStreamer();

        JobExecutionException failure = runJob(streamer, "streamPrefetchDuration",
                JobBuilder.newJob(StreamPrefetchJob.class).withIdentity(JobKey.jobKey("StreamPrefetch-duration", "test"))
                        .usingJobData("streamName", "clip").usingJobData("seekTime", "PT1M30S"));

        assertNull("job failed: " + failure, failure);
        assertEquals(Duration.ofSeconds(90), streamer.prefetched.get(1, TimeUnit.SECONDS).getSeekTime());
    }

    @Test
    public void streamPrefetchWithoutSeekTimeStartsAtTheBeginning() throws Exception {
        FakeStreamer streamer = new FakeStreamer();

        JobExecutionException failure = runJob(streamer, "streamPrefetchNoSeek",
                JobBuilder.newJob(StreamPrefetchJob.class).withIdentity(JobKey.jobKey("StreamPrefetch-noseek", "test"))
                        .usingJobData("streamName", "clip"));

        assertNull("job failed: " + failure, failure);
        assertNull(streamer.prefetched.get(1, TimeUnit.SECONDS).getSeekTime());
    }

    /**
     * Runs the job once against {@code streamer}, and returns how it failed, or null. Takes
     * STREAMER_KEY_LOCK because the scheduler is shared and holds one streamer name at a time.
     */
    private static JobExecutionException runJob(FakeStreamer streamer, String id, JobBuilder job) throws Exception {
        synchronized (STREAMER_KEY_LOCK) {
            return runJob0(streamer, id, job);
        }
    }

    private static JobExecutionException runJob0(FakeStreamer streamer, String id, JobBuilder job) throws Exception {
        ObjectName name = new ObjectName("net.akaritakai.stream.test:type=Streamer,id=" + id);
        JobDetail detail = job.storeDurably().build();
        JobKey jobKey = detail.getKey();
        String listener = id + "Recorder";
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        server.registerMBean(new StandardMBean(streamer, StreamerMBean.class), name);
        Scheduler scheduler = TestDatabase.scheduler();
        try {
            Utils.set(scheduler, StreamerMBean.KEY, name);
            CompletableFuture<JobExecutionException> outcome = new CompletableFuture<>();
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return listener;
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    outcome.complete(jobException);
                }
            }, KeyMatcher.keyEquals(jobKey));
            scheduler.addJob(detail, true);
            scheduler.start();
            scheduler.triggerJob(jobKey);

            return outcome.get(10, TimeUnit.SECONDS);
        } finally {
            scheduler.getListenerManager().removeJobListener(listener);
            server.unregisterMBean(name);
        }
    }
}
