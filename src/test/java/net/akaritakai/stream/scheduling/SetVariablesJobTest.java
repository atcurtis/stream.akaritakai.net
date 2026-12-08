package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.jobs.SetVariablesJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;
import org.quartz.impl.matchers.KeyMatcher;
import org.quartz.listeners.JobListenerSupport;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.StandardMBean;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;

@Category(UnitTests.class)
public class SetVariablesJobTest {

    public static class InMemoryState extends ConcurrentHashMap<String, Object> implements StateStoreMBean {
    }

    @Test
    public void applyPutsAndDeletes() {
        Map<String, Object> state = new HashMap<>(Map.of("gone", "x"));
        SetVariablesJob.apply(state, Map.of("slot1.title", "Kuma EP 7", "gone", "__delete__"));
        assertEquals(Map.of("slot1.title", "Kuma EP 7"), state);
    }

    @Test
    public void applyKeepsTheExistingTypeWhenTheTextFits() {
        Map<String, Object> state = new java.util.HashMap<>(Map.of(
                "count", 5L, "live", Boolean.TRUE, "ratio", 1.5d, "title", "old"));
        SetVariablesJob.apply(state, Map.of("count", "6", "live", "false", "ratio", "n/a", "title", "7", "fresh", "8"));
        assertEquals(6L, state.get("count"));
        assertEquals(Boolean.FALSE, state.get("live"));
        assertEquals("n/a", state.get("ratio"));
        assertEquals("7", state.get("title"));
        assertEquals("8", state.get("fresh"));
    }

    @Test
    public void everySetVariablesTriggerAppliesMissedChangesInOrder() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        JobKey setVariables = JobKey.jobKey("SetVariables-policy", "test");
        JobKey other = JobKey.jobKey("other-policy", "test");
        scheduler.addJob(JobBuilder.newJob(SetVariablesJob.class).withIdentity(setVariables).storeDurably().build(), true);
        scheduler.addJob(JobBuilder.newJob(net.akaritakai.stream.scheduling.jobs.DoesNothing.class)
                .withIdentity(other).storeDurably().build(), true);
        Date later = Date.from(Instant.now().plusSeconds(3600));
        // Created the way a script or raw API call would: default misfire policy.
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity("policy-sv", "test").forJob(setVariables)
                .startAt(later).build());
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity("policy-cron", "test").forJob(setVariables)
                .withSchedule(CronScheduleBuilder.cronSchedule("0 0 17 ? * THU")).build());
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity("policy-other", "test").forJob(other)
                .startAt(later).build());
        try {
            assertEquals(Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY,
                    scheduler.getTrigger(TriggerKey.triggerKey("policy-sv", "test")).getMisfireInstruction());
            assertEquals(Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY,
                    scheduler.getTrigger(TriggerKey.triggerKey("policy-cron", "test")).getMisfireInstruction());
            assertEquals(Trigger.MISFIRE_INSTRUCTION_SMART_POLICY,
                    scheduler.getTrigger(TriggerKey.triggerKey("policy-other", "test")).getMisfireInstruction());
        } finally {
            scheduler.deleteJob(setVariables);
            scheduler.deleteJob(other);
        }
    }

    @Test
    public void missedChangesApplyInScheduledOrder() throws Exception {
        InMemoryState testState = new InMemoryState();
        ObjectName name = new ObjectName("net.akaritakai.stream.test:type=StateStore,id=missedChanges");
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        server.registerMBean(new StandardMBean(testState, StateStoreMBean.class), name);
        try {
            Scheduler scheduler = TestDatabase.scheduler();
            Utils.set(scheduler, StateStoreMBean.KEY, name);

            JobKey jobKey = JobKey.jobKey("SetVariables-missedChanges", "test");
            List<String> applied = Collections.synchronizedList(new ArrayList<>());
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return "missedChangesRecorder";
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    applied.add(context.getMergedJobDataMap().getString("order.v"));
                }
            }, KeyMatcher.keyEquals(jobKey));

            JobDetail job = JobBuilder.newJob(SetVariablesJob.class).withIdentity(jobKey).storeDurably().build();
            Instant now = Instant.now();
            Set<Trigger> triggers = new HashSet<>();
            for (int i = 1; i <= 3; i++) {
                triggers.add(TriggerBuilder.newTrigger()
                        .withIdentity("missed-" + i, "test")
                        .forJob(jobKey)
                        .usingJobData("order.v", String.valueOf(i))
                        .startAt(Date.from(now.minusSeconds(360 - 60L * i)))
                        .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                                .withMisfireHandlingInstructionIgnoreMisfires())
                        .build());
            }
            scheduler.scheduleJob(job, triggers, true);
            scheduler.start();

            long deadline = System.currentTimeMillis() + 10_000;
            while (applied.size() < 3 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertEquals(List.of("1", "2", "3"), applied);
            assertEquals("3", testState.get("order.v"));
        } finally {
            server.unregisterMBean(name);
        }
    }
}
