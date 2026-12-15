package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.jobs.AbstractJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerBuilder;
import org.quartz.impl.matchers.KeyMatcher;
import org.quartz.listeners.JobListenerSupport;

/**
 * A failed job with SchedulerRetryCount set is run again, up to that many times. The tests use the shortest retry
 * delay, 500 ms.
 */
@Category(UnitTests.class)
public class SchedulerRetryListenerTest {

    /** Records the "p" parameter it ran with, by job name (test methods run in parallel), then fails or not. */
    public static class RecordingJob extends AbstractJob {
        static final Map<String, List<String>> RUNS = new ConcurrentHashMap<>();

        @Override
        protected void execute0(JobExecutionContext context) throws JobExecutionException {
            String name = context.getJobDetail().getKey().getName();
            RUNS.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>())
                    .add(context.getMergedJobDataMap().getString("p"));
            if (name.startsWith("fails")) {
                throw new JobExecutionException("boom");
            }
        }
    }

    /** Runs the named job once from a trigger with the given data, waits for any retries, returns its runs. */
    private static List<String> runs(String jobName, Map<String, String> data, int expectedRuns) throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        scheduler.getListenerManager().addJobListener(new SchedulerRetryListener());
        JobKey key = JobKey.jobKey(jobName + "-" + System.nanoTime(), "test");
        try {
            scheduler.addJob(JobBuilder.newJob(RecordingJob.class).withIdentity(key).storeDurably().build(), true);
            TriggerBuilder<?> trigger = TriggerBuilder.newTrigger().withIdentity(key.getName(), "test").forJob(key)
                    .startNow();
            data.forEach(trigger::usingJobData);
            scheduler.scheduleJob(trigger.build());
            scheduler.start();
            long deadline = System.currentTimeMillis() + 3000L * (expectedRuns + 1);
            while (RecordingJob.RUNS.getOrDefault(key.getName(), List.of()).size() < expectedRuns
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            // Long enough for one more retry at the tests' 500 ms delay, if one were wrongly scheduled.
            Thread.sleep(2000);
            return RecordingJob.RUNS.getOrDefault(key.getName(), List.of());
        } finally {
            scheduler.deleteJob(key);
        }
    }

    @Test
    public void aFailingJobIsRetriedUpToTheCount() throws Exception {
        assertEquals(List.of("x", "x", "x"),
                runs("fails-count", Map.of("SchedulerRetryCount", "2", "SchedulerRetryDelay", "500", "p", "x"), 3));
    }

    @Test
    public void retriesStartFromTheTriggersOwnParametersNotTheExpandedOnes() throws Exception {
        // $${...} expands to a literal ${...}: if a retry reused the expanded value it would fail to expand.
        assertEquals(List.of("${literal}", "${literal}"),
                runs("fails-escape",
                        Map.of("SchedulerRetryCount", "1", "SchedulerRetryDelay", "500", "p", "$${literal}"), 2));
    }

    @Test
    public void aJobWhoseParametersCannotBeExpandedIsNotRetried() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        scheduler.getListenerManager().addJobListener(new SchedulerRetryListener());
        JobKey key = JobKey.jobKey("unexpandable-" + System.nanoTime(), "test");
        List<JobExecutionException> failures = new CopyOnWriteArrayList<>();
        scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
            @Override
            public String getName() {
                return key.getName();
            }

            @Override
            public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                failures.add(jobException);
            }
        }, KeyMatcher.keyEquals(key));
        try {
            scheduler.addJob(JobBuilder.newJob(RecordingJob.class).withIdentity(key).storeDurably().build(), true);
            scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(key.getName(), "test").forJob(key)
                    .usingJobData("SchedulerRetryCount", "2").usingJobData("SchedulerRetryDelay", "500")
                    .usingJobData("p", "${durationMillis:nonsense}").startNow().build());
            scheduler.start();
            long deadline = System.currentTimeMillis() + 10_000;
            while (failures.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            // Long enough for a retry at the 500 ms delay, if one were wrongly scheduled.
            Thread.sleep(2000);
            assertEquals(failures.toString(), 1, failures.size());
            assertTrue(failures.toString(), failures.get(0).getMessage().startsWith("Job parameter p: durationMillis"));
        } finally {
            scheduler.getListenerManager().removeJobListener(key.getName());
            scheduler.deleteJob(key);
        }
    }

    @Test
    public void aJobThatSucceedsIsNotRetried() throws Exception {
        assertEquals(List.of("x"),
                runs("succeeds", Map.of("SchedulerRetryCount", "2", "SchedulerRetryDelay", "500", "p", "x"), 1));
    }

    @Test
    public void withoutAValidCountThereIsNoRetry() throws Exception {
        assertEquals(List.of("x"), runs("fails-none", Map.of("p", "x"), 1));
        assertEquals(List.of("x"),
                runs("fails-bad", Map.of("SchedulerRetryCount", "two", "SchedulerRetryDelay", "500", "p", "x"), 1));
    }
}
