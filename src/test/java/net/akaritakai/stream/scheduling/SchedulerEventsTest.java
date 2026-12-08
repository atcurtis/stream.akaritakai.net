package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;

import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class SchedulerEventsTest {
    public static class NoopJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    /** Lines mentioning key; other tests share the scheduler, so their events arrive too. */
    private static List<String> about(List<String> lines, String key) {
        return lines.stream().filter(line -> line.contains("\"key\":\"" + key + "\"")).toList();
    }

    private static boolean has(List<String> lines, String event, String key) {
        return lines.contains("{\"event\":\"" + event + "\",\"key\":\"" + key + "\"}");
    }

    private static void waitFor(List<String> lines, String event, String key) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!has(lines, event, key) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue("expected " + event + " for " + key + " in " + about(lines, key), has(lines, event, key));
    }

    @Test
    public void reportsChangesToJobsAndTriggers() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        SchedulerEvents events = new SchedulerEvents("eventsTest-changes");
        List<String> lines = new CopyOnWriteArrayList<>();
        events.attach(scheduler);
        Runnable unsubscribe = events.subscribe(lines::add);
        JobKey job = JobKey.jobKey("events-job", "events-test");
        TriggerKey trigger = TriggerKey.triggerKey("events-trigger", "events-test");
        try {
            scheduler.addJob(JobBuilder.newJob(NoopJob.class).withIdentity(job).storeDurably().build(), true);
            scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(trigger).forJob(job)
                    .startAt(new Date(System.currentTimeMillis() + 3_600_000)).build());
            scheduler.pauseTrigger(trigger);
            scheduler.resumeTrigger(trigger);
            scheduler.unscheduleJob(trigger);
            scheduler.deleteJob(job);

            waitFor(lines, "jobAdded", "events-test.events-job");
            waitFor(lines, "jobScheduled", "events-test.events-trigger");
            waitFor(lines, "triggerPaused", "events-test.events-trigger");
            waitFor(lines, "triggerResumed", "events-test.events-trigger");
            waitFor(lines, "jobUnscheduled", "events-test.events-trigger");
            waitFor(lines, "jobDeleted", "events-test.events-job");
        } finally {
            unsubscribe.run();
            events.detach(scheduler);
        }
    }

    @Test
    public void reportsARunFromFiringToTheTriggerGoingAway() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        SchedulerEvents events = new SchedulerEvents("eventsTest-run");
        List<String> lines = new CopyOnWriteArrayList<>();
        events.attach(scheduler);
        Runnable unsubscribe = events.subscribe(lines::add);
        JobKey job = JobKey.jobKey("events-run-job", "events-test");
        try {
            scheduler.scheduleJob(JobBuilder.newJob(NoopJob.class).withIdentity(job).build(),
                    TriggerBuilder.newTrigger().withIdentity("events-run", "events-test").startNow().build());
            scheduler.start();

            waitFor(lines, "triggerFired", "events-test.events-run");
            waitFor(lines, "jobToBeExecuted", "events-test.events-run-job");
            waitFor(lines, "jobWasExecuted", "events-test.events-run-job");
            waitFor(lines, "triggerFinalized", "events-test.events-run");
        } finally {
            unsubscribe.run();
            events.detach(scheduler);
        }
    }

    @Test
    public void unsubscribedListenersHearNothing() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        SchedulerEvents events = new SchedulerEvents("eventsTest-unsubscribe");
        List<String> lines = new CopyOnWriteArrayList<>();
        events.attach(scheduler);
        try {
            events.subscribe(lines::add).run();
            JobKey job = JobKey.jobKey("events-quiet", "events-test");
            scheduler.addJob(JobBuilder.newJob(NoopJob.class).withIdentity(job).storeDurably().build(), true);
            scheduler.deleteJob(job);
            Thread.sleep(200);
            assertEquals(List.of(), lines);
        } finally {
            events.detach(scheduler);
        }
    }

    @Test
    public void aFailingSubscriberDoesNotStopTheOthers() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        SchedulerEvents events = new SchedulerEvents("eventsTest-failing");
        List<String> lines = new CopyOnWriteArrayList<>();
        events.attach(scheduler);
        Runnable failing = events.subscribe(line -> {
            throw new IllegalStateException("client gone");
        });
        Runnable working = events.subscribe(lines::add);
        JobKey job = JobKey.jobKey("events-failing", "events-test");
        try {
            scheduler.addJob(JobBuilder.newJob(NoopJob.class).withIdentity(job).storeDurably().build(), true);
            waitFor(lines, "jobAdded", "events-test.events-failing");
        } finally {
            failing.run();
            working.run();
            scheduler.deleteJob(job);
            events.detach(scheduler);
        }
    }
}
