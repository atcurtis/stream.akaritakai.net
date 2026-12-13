package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;

/** Editing a trigger in place: a new schedule, or new description and job data on the same schedule. */
@Category(UnitTests.class)
public class TriggerUpdatesTest {
    public static class Noop implements Job {
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    private static final TimeZone LA = TimeZone.getTimeZone("America/Los_Angeles");

    private Scheduler scheduler;
    private JobKey job;
    private JobKey otherJob;
    private TriggerKey key;

    @Before
    public void setUp() throws Exception {
        scheduler = TestDatabase.scheduler();
        String id = UUID.randomUUID().toString().substring(0, 8);
        job = JobKey.jobKey("job-" + id, "update-test");
        otherJob = JobKey.jobKey("other-" + id, "update-test");
        key = TriggerKey.triggerKey("trigger-" + id, "update-test");
        for (JobKey k : new JobKey[] {job, otherJob}) {
            scheduler.addJob(JobBuilder.newJob(Noop.class).withIdentity(k).storeDurably().build(), true);
        }
    }

    @After
    public void tearDown() throws Exception {
        scheduler.deleteJob(job);
        scheduler.deleteJob(otherJob);
    }

    private TriggerBuilder<Trigger> trigger(JobKey forJob) {
        return TriggerBuilder.newTrigger().withIdentity(key).forJob(forJob);
    }

    private Trigger daily(int hour, Map<String, String> data, String description) {
        TriggerBuilder<CronTrigger> builder = trigger(job).withDescription(description)
                .withSchedule(CronScheduleBuilder.dailyAtHourAndMinute(hour, 0).inTimeZone(LA));
        data.forEach(builder::usingJobData);
        return builder.build();
    }

    @Test
    public void aNewScheduleDescriptionAndDataReplaceTheTriggerInPlace() throws Exception {
        scheduler.scheduleJob(daily(9, Map.of("a", "1"), "old"));

        Instant next = TriggerUpdates.replace(scheduler, daily(18, Map.of("b", "2\nline two"), "new"));

        CronTrigger updated = (CronTrigger) scheduler.getTrigger(key);
        assertEquals("0 0 18 ? * *", updated.getCronExpression());
        assertEquals("new", updated.getDescription());
        assertEquals(Map.of("b", "2\nline two"), Map.copyOf(updated.getJobDataMap().getWrappedMap()));
        assertEquals(updated.getNextFireTime().toInstant(), next);
    }

    @Test
    public void aPausedTriggerStaysPaused() throws Exception {
        scheduler.scheduleJob(daily(9, Map.of(), "old"));
        scheduler.pauseTrigger(key);

        TriggerUpdates.replace(scheduler, daily(18, Map.of(), "new"));
        assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(key));

        TriggerUpdates.replaceData(scheduler, key, job, "newer", Map.of());
        assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(key));
    }

    @Test
    public void aTriggersJobCannotBeChanged() throws Exception {
        scheduler.scheduleJob(daily(9, Map.of("a", "1"), "old"));

        Trigger other = trigger(otherJob).withSchedule(CronScheduleBuilder.dailyAtHourAndMinute(18, 0)).build();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TriggerUpdates.replace(scheduler, other));
        assertTrue(e.getMessage(), e.getMessage().startsWith("A trigger's job can't be changed"));
        assertThrows(IllegalArgumentException.class,
                () -> TriggerUpdates.replaceData(scheduler, key, otherJob, "x", Map.of()));
        assertEquals("old", scheduler.getTrigger(key).getDescription());
    }

    @Test
    public void anUnknownTriggerCannotBeUpdated() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TriggerUpdates.replace(scheduler, daily(9, Map.of(), "x")));
        assertEquals("No trigger " + key, e.getMessage());
    }

    @Test
    public void newDataOnTheSameScheduleKeepsWhenItNextFires() throws Exception {
        Date start = Date.from(Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
        scheduler.scheduleJob(trigger(job).startAt(start).usingJobData("a", "1")
                .withSchedule(SimpleScheduleBuilder.repeatHourlyForTotalCount(5)).build());

        Instant next = TriggerUpdates.replaceData(scheduler, key, job, "described", Map.of("b", "2"));

        SimpleTrigger updated = (SimpleTrigger) scheduler.getTrigger(key);
        assertEquals(start, updated.getNextFireTime());
        assertEquals(start.toInstant(), next);
        assertEquals(3_600_000L, updated.getRepeatInterval());
        assertEquals(4, updated.getRepeatCount());
        assertEquals("described", updated.getDescription());
        assertEquals(Map.of("b", "2"), Map.copyOf(updated.getJobDataMap().getWrappedMap()));
    }
}
