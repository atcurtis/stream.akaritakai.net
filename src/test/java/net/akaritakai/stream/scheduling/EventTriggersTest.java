package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;

import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Triggers in the group AUTO, which fire when something happens rather than at a time. */
@Category(UnitTests.class)
public class EventTriggersTest {
    private static final Map<String, BlockingQueue<Map<String, Object>>> RUNS = new ConcurrentHashMap<>();

    public static class Recorder implements Job {
        @Override
        public void execute(JobExecutionContext context) {
            RUNS.get(context.getJobDetail().getKey().getName()).add(
                    new HashMap<>(context.getMergedJobDataMap().getWrappedMap()));
        }
    }

    private Scheduler scheduler;
    private JobKey job;
    private TriggerKey key;
    private BlockingQueue<Map<String, Object>> runs;

    @Before
    public void setUp() throws Exception {
        scheduler = TestDatabase.scheduler();
        job = JobKey.jobKey("event-" + UUID.randomUUID(), "event-test");
        key = TriggerKey.triggerKey("Test-" + UUID.randomUUID(), "AUTO");
        runs = new LinkedBlockingQueue<>();
        RUNS.put(job.getName(), runs);
        scheduler.addJob(JobBuilder.newJob(Recorder.class).withIdentity(job).storeDurably()
                .usingJobData("from", "job").usingJobData("job", "yes").build(), true);
        scheduler.start();
    }

    @After
    public void tearDown() throws Exception {
        TestDatabase.deleteJob(job);
    }

    private void addTrigger(Map<String, String> data) throws Exception {
        TriggerBuilder<Trigger> builder = TriggerBuilder.newTrigger().withIdentity(key).forJob(job)
                .startAt(Date.from(Instant.parse("9999-12-31T00:00:00Z")));
        data.forEach(builder::usingJobData);
        scheduler.scheduleJob(builder.build());
    }

    private void fire(Map<String, String> data) {
        EventTriggers.fireAutoTrigger(scheduler, key.getName(), data);
    }

    private Map<String, Object> nextRun() throws Exception {
        Map<String, Object> run = runs.poll(10, TimeUnit.SECONDS);
        assertNotNull("the job didn't run", run);
        return run;
    }

    @Test
    public void runsTheTriggersJobEachTimeAndKeepsTheTrigger() throws Exception {
        addTrigger(Map.of());
        fire(Map.of("n", "1"));
        assertEquals("1", nextRun().get("n"));
        fire(Map.of("n", "2"));
        assertEquals("2", nextRun().get("n"));
        assertTrue(scheduler.checkExists(key));
    }

    @Test
    public void theTriggersJobDataWinsOverTheEventsAndTheEventsOverTheJobs() throws Exception {
        addTrigger(Map.of("message", "mine", "extra", "x"));
        fire(Map.of("message", "theirs", "from", "event"));
        assertEquals(Map.of("message", "mine", "extra", "x", "from", "event", "job", "yes"), nextRun());
    }

    @Test
    public void detailsWithoutAValueAreLeftOut() throws Exception {
        addTrigger(Map.of());
        Map<String, String> data = new HashMap<>();
        data.put("status", "OFFLINE");
        data.put("seekTime", null);
        fire(data);
        Map<String, Object> run = nextRun();
        assertEquals("OFFLINE", run.get("status"));
        assertFalse(run.containsKey("seekTime"));
    }

    @Test
    public void whatAViewerTypesIsNotExpanded() throws Exception {
        addTrigger(Map.of());
        for (String text : new String[]{"${localStorage:secret}", "$${localStorage:secret}", "a ${b} ${c", "$5 {x}",
                "${a:-${localStorage:secret}}", "${a ${localStorage:secret}", "-${b} 100% + \u00e9\ud83c\udf89}", "\\${b}"}) {
            fire(Map.of("message", text));
            Map<String, Object> run = nextRun();
            // As AbstractJob does before a job reads its data
            JobParameters.expand(run, () -> Map.of("secret", "leaked"));
            assertEquals(text, run.get("message"));
        }
    }

    @Test
    public void aPausedTriggerStaysQuiet() throws Exception {
        addTrigger(Map.of());
        scheduler.pauseTrigger(key);
        fire(Map.of());
        assertNull(runs.poll(500, TimeUnit.MILLISECONDS));
        scheduler.resumeTrigger(key);
        fire(Map.of());
        nextRun();
    }

    @Test
    public void nothingHappensWithoutATrigger() throws Exception {
        fire(Map.of());
        assertNull(runs.poll(300, TimeUnit.MILLISECONDS));
    }
}
