package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.models.stream.request.StreamResumeRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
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

    /** Counts stopStream calls; nothing else is used. */
    public static class FakeStreamer extends NotificationBroadcasterSupport implements StreamerMBean {
        final AtomicInteger stops = new AtomicInteger();

        @Override public void stopStream() { stops.incrementAndGet(); }
        @Override public String getState() { return "{}"; }
        @Override public void resumeStream(StreamResumeRequest request) { }
        @Override public void pauseStream() { }
        @Override public void startStream(StreamStartRequest request) { }
        @Override public void prefetchStream(StreamPrefetchRequest request) { }
        @Override public List<String> listStreams(String filter) { return List.of(); }
        @Override public String getStatus() { return ""; }
        @Override public boolean isLive() { return false; }
        @Override public String getCurrentPlaylist() { return null; }
        @Override public String getCurrentMediaName() { return null; }
        @Override public Duration getCurrentDuration() { return null; }
        @Override public Instant getCurrentStartTime() { return null; }
        @Override public Instant getCurrentEndTime() { return null; }
    }

    @Test
    public void streamStopStopsTheStreamer() throws Exception {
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
}
