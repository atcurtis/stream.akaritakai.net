package net.akaritakai.stream.handler.quartz;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.ScheduleEntry;
import net.akaritakai.stream.models.quartz.request.CreateTriggerRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.TestDatabase;
import net.akaritakai.stream.scheduling.TriggerUpdates;
import net.akaritakai.stream.scheduling.TriggerUpdatesTest;
import net.akaritakai.stream.scheduling.Utils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;

/** /quartz/trigger/update: a request with a schedule replaces the trigger; one without keeps its schedule. */
@Category(UnitTests.class)
public class UpdateTriggerTest {
    private Scheduler scheduler;
    private ScheduleManagerMBean manager;
    private KeyEntry job;
    private KeyEntry key;

    @Before
    public void setUp() throws Exception {
        scheduler = TestDatabase.scheduler();
        String id = UUID.randomUUID().toString().substring(0, 8);
        job = KeyEntry.builder().name("job-" + id).group("update-handler-test").build();
        key = KeyEntry.builder().name("trigger-" + id).group("update-handler-test").build();
        scheduler.addJob(JobBuilder.newJob(TriggerUpdatesTest.Noop.class).withIdentity(Utils.jobKey(job))
                .storeDurably().build(), true);
        // The manager's two update operations, on the test scheduler.
        manager = (ScheduleManagerMBean) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ScheduleManagerMBean.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "rescheduleTrigger" -> TriggerUpdates.replace(scheduler, (Trigger) args[0]);
                    case "updateTriggerData" -> TriggerUpdates.replaceData(scheduler,
                            Utils.triggerKey((KeyEntry) args[0]), Utils.jobKey((KeyEntry) args[1]),
                            (String) args[2], castMap(args[3]));
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> castMap(Object map) {
        return (Map<String, String>) map;
    }

    @After
    public void tearDown() throws Exception {
        scheduler.deleteJob(Utils.jobKey(job));
    }

    private CreateTriggerRequest.CreateTriggerRequestBuilder request() {
        return CreateTriggerRequest.builder().triggerKey(key).jobKey(job).priority(5);
    }

    private void scheduleRepeating(Date start) throws Exception {
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(Utils.triggerKey(key))
                .forJob(Utils.jobKey(job)).startAt(start).usingJobData("a", "1")
                .withSchedule(SimpleScheduleBuilder.repeatHourlyForever()).build());
    }

    @Test
    public void aRequestWithAScheduleReplacesTheSchedule() throws Exception {
        scheduleRepeating(new Date(System.currentTimeMillis() + 3_600_000L));

        Instant next = UpdateTriggerHandler.update(manager, request().description("weekly")
                .schedule(ScheduleEntry.builder().type(ScheduleEntry.ScheduleType.CRON)
                        .cronExpression("0 0 17 ? * THU").timeZone(java.time.ZoneId.of("America/Los_Angeles")).build())
                .jobDataMap(Map.of("message", "line one\nline two")).build());

        CronTrigger updated = (CronTrigger) scheduler.getTrigger(TriggerKey.triggerKey(key.getName(), key.getGroup()));
        assertEquals("0 0 17 ? * THU", updated.getCronExpression());
        assertEquals("America/Los_Angeles", updated.getTimeZone().getID());
        assertEquals("weekly", updated.getDescription());
        assertEquals("line one\nline two", updated.getJobDataMap().getString("message"));
        assertEquals(updated.getNextFireTime().toInstant(), next);
    }

    @Test
    public void aRequestWithoutAScheduleKeepsTheSchedule() throws Exception {
        Date start = Date.from(Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
        scheduleRepeating(start);

        UpdateTriggerHandler.update(manager, request().description("kept").jobDataMap(Map.of("b", "2")).build());

        SimpleTrigger updated = (SimpleTrigger) scheduler.getTrigger(Utils.triggerKey(key));
        assertEquals(start, updated.getNextFireTime());
        assertEquals(3_600_000L, updated.getRepeatInterval());
        assertEquals(SimpleTrigger.REPEAT_INDEFINITELY, updated.getRepeatCount());
        assertEquals("kept", updated.getDescription());
        assertEquals(Map.of("b", "2"), Map.copyOf(updated.getJobDataMap().getWrappedMap()));
    }

    @Test
    public void aMissingTriggerIsReported() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> UpdateTriggerHandler.update(manager, request().build()));
        assertEquals("No trigger " + Utils.triggerKey(key), e.getMessage());
    }

    @Test
    public void anotherJobIsRefused() throws Exception {
        scheduleRepeating(new Date(System.currentTimeMillis() + 3_600_000L));
        JobKey other = JobKey.jobKey("other", "update-handler-test");
        assertThrows(IllegalArgumentException.class, () -> UpdateTriggerHandler.update(manager, request()
                .jobKey(KeyEntry.builder().name(other.getName()).group(other.getGroup()).build()).build()));
    }
}
