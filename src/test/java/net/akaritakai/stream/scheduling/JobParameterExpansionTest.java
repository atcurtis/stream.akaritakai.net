package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.StandardMBean;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.jobs.AbstractJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.KeyMatcher;
import org.quartz.listeners.JobListenerSupport;

/** Job parameters are expanded from the variable store before a job runs. */
@Category(UnitTests.class)
public class JobParameterExpansionTest {

    /** Records the parameter it ran with. */
    public static class RecordingJob extends AbstractJob {
        /** By job name: test methods run in parallel. */
        static final Map<String, List<String>> RAN_WITH = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        protected void execute0(JobExecutionContext context) {
            RAN_WITH.computeIfAbsent(context.getJobDetail().getKey().getName(), k -> new CopyOnWriteArrayList<>())
                    .add(context.getMergedJobDataMap().getString("streamName"));
        }
    }

    private record Outcome(List<String> ranWith, JobExecutionException error) {}

    private Outcome fire(String streamName) throws Exception {
        SetVariablesJobTest.InMemoryState state = new SetVariablesJobTest.InMemoryState();
        state.put("nextEpisode", "Kuma EP 7");
        ObjectName name = new ObjectName("net.akaritakai.stream.test:type=StateStore,id=expansion" + System.nanoTime());
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        server.registerMBean(new StandardMBean(state, StateStoreMBean.class), name);
        JobKey jobKey = JobKey.jobKey("expansion-" + System.nanoTime(), "test");
        Scheduler scheduler = TestDatabase.scheduler();
        try {
            Utils.set(scheduler, StateStoreMBean.KEY, name);
            List<Outcome> outcomes = new CopyOnWriteArrayList<>();
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return "expansion-" + jobKey.getName();
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    outcomes.add(new Outcome(RecordingJob.RAN_WITH.getOrDefault(jobKey.getName(), List.of()), jobException));
                }
            }, KeyMatcher.keyEquals(jobKey));
            JobDetail job = JobBuilder.newJob(RecordingJob.class).withIdentity(jobKey).storeDurably().build();
            scheduler.addJob(job, true);
            scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(jobKey.getName(), "test").forJob(jobKey)
                    .usingJobData("streamName", streamName).startNow().build());
            scheduler.start();
            long deadline = System.currentTimeMillis() + 10_000;
            while (outcomes.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertEquals(1, outcomes.size());
            // The stored trigger keeps the reference, for the next run. Read it once: the scheduler thread removes
            // this one-shot trigger at any moment now.
            Trigger stored = scheduler.getTrigger(TriggerKey.triggerKey(jobKey.getName(), "test"));
            assertTrue(stored == null || streamName.equals(stored.getJobDataMap().getString("streamName")));
            return outcomes.get(0);
        } finally {
            deleteJob(scheduler, jobKey);
            server.unregisterMBean(name);
        }
    }

    /**
     * Deletes the job, retrying while its trigger is being removed. Quartz's deleteJob lists the job's triggers and
     * then unschedules each, failing with "Unable to unschedule trigger" if one is gone by then. Job listeners hear
     * of a run before the scheduler thread removes the one-shot trigger that fired it, so that can happen here.
     * Each attempt lists the triggers afresh; a failure that persists still fails the test.
     */
    private static void deleteJob(Scheduler scheduler, JobKey jobKey) throws SchedulerException {
        for (int attempt = 1; ; attempt++) {
            try {
                scheduler.deleteJob(jobKey);
                return;
            } catch (SchedulerException e) {
                if (attempt == 10) {
                    throw e;
                }
            }
        }
    }

    @Test
    public void aJobRunsWithItsParametersExpanded() throws Exception {
        Outcome outcome = fire("${localStorage:nextEpisode}");
        assertNull(outcome.error());
        assertEquals(List.of("Kuma EP 7"), outcome.ranWith());
    }

    @Test
    public void aTimeOfDayCountsFromWhenTheTriggerWasDueInItsTimeZone() throws Exception {
        // A zone other than the server's.
        java.time.ZoneId zone = java.time.ZoneId.systemDefault().getRules().getOffset(java.time.Instant.now())
                .equals(java.time.ZoneOffset.ofHours(9)) ? java.time.ZoneId.of("UTC") : java.time.ZoneId.of("Asia/Tokyo");
        java.time.ZonedDateTime due = java.time.ZonedDateTime.of(2026, 7, 2, 12, 0, 0, 0, zone);
        Map<String, Object> data = new java.util.HashMap<>(Map.of("streamName", "${epochTime:12:00}"));
        Trigger trigger = TriggerBuilder.newTrigger().withIdentity("epochTime", "test")
                .withSchedule(org.quartz.CronScheduleBuilder.cronSchedule("0 0 12 * * ?")
                        .inTimeZone(java.util.TimeZone.getTimeZone(zone))).build();
        JobExecutionContext context = (JobExecutionContext) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{JobExecutionContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getTrigger" -> trigger;
                    case "getScheduledFireTime" -> java.util.Date.from(due.toInstant());
                    case "getMergedJobDataMap" -> new org.quartz.JobDataMap(data) {
                        @Override
                        public Map<String, Object> getWrappedMap() {
                            return data;
                        }
                    };
                    case "getJobDetail" -> JobBuilder.newJob(RecordingJob.class).withIdentity("epochTime", "test").build();
                    default -> null;
                });
        new RecordingJob().execute(context);
        assertEquals(String.valueOf(due.toInstant().toEpochMilli()), data.get("streamName"));
    }

    @Test
    public void aMissingVariableFailsTheRunWithoutRunningTheJob() throws Exception {
        Outcome outcome = fire("${localStorage:noSuchVariable}");
        assertNotNull(outcome.error());
        String message = String.valueOf(outcome.error().getMessage());
        assertTrue(message, message.contains("streamName") && message.contains("localStorage:noSuchVariable"));
        assertEquals(List.of(), outcome.ranWith());
    }

    @Test
    public void chatSendReadsItsParametersFromTheJobData() {
        var request = net.akaritakai.stream.scheduling.jobs.ChatSendJob.buildRequest(
                new org.quartz.JobDataMap(Map.of("ChatMessageType", "TEXT", "nickname", "Host", "message", "hi")));
        assertEquals("Host", request.getNickname());
        assertEquals("hi", request.getMessage());
    }
}
