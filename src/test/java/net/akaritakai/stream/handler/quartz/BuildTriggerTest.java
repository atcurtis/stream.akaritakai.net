package net.akaritakai.stream.handler.quartz;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.ScheduleEntry;
import net.akaritakai.stream.models.quartz.request.CreateTriggerRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class BuildTriggerTest {

    private static CreateTriggerRequest.CreateTriggerRequestBuilder request(ScheduleEntry schedule) {
        return CreateTriggerRequest.builder()
                .triggerKey(KeyEntry.builder().name("t").group("DEFAULT").build())
                .jobKey(KeyEntry.builder().name("SetVariables").group("DEFAULT").build())
                .priority(5)
                .schedule(schedule);
    }

    @Test
    public void simpleWithoutIntervalFiresOnce() {
        Instant startAt = Instant.parse("2030-01-03T01:00:00Z");
        Trigger trigger = CreateTriggerHandler.buildTrigger(request(
                ScheduleEntry.builder().type(ScheduleEntry.ScheduleType.SIMPLE).build())
                .startAt(startAt).build());
        assertTrue(trigger instanceof SimpleTrigger);
        SimpleTrigger simple = (SimpleTrigger) trigger;
        assertEquals(0, simple.getRepeatCount());
        assertEquals(Date.from(startAt), simple.getStartTime());
        ((org.quartz.spi.OperableTrigger) simple).computeFirstFireTime(null);
        ((org.quartz.spi.OperableTrigger) simple).triggered(null);
        assertFalse(simple.mayFireAgain());
    }

    @Test
    public void simpleWithIntervalAndNoCountRepeatsForever() {
        Trigger trigger = CreateTriggerHandler.buildTrigger(request(
                ScheduleEntry.builder().type(ScheduleEntry.ScheduleType.SIMPLE).interval(Duration.ofMinutes(5)).build())
                .build());
        assertEquals(SimpleTrigger.REPEAT_INDEFINITELY, ((SimpleTrigger) trigger).getRepeatCount());
    }

    @Test
    public void ignoreMisfirePolicyIsKept() {
        Trigger trigger = CreateTriggerHandler.buildTrigger(request(
                ScheduleEntry.builder().type(ScheduleEntry.ScheduleType.SIMPLE).misfireInstruction(-1).build())
                .startAt(Instant.parse("2030-01-03T01:00:00Z")).build());
        assertEquals(Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY, trigger.getMisfireInstruction());
    }

    @Test
    public void oneTimeTriggerInThePastIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> CreateTriggerHandler.buildTrigger(
                request(ScheduleEntry.builder().type(ScheduleEntry.ScheduleType.SIMPLE).build())
                        .startAt(Instant.now().minusSeconds(60)).build()));
        assertTrue(e.getMessage(), e.getMessage().contains("past"));
    }

    @Test
    public void repeatingOrCronTriggerMayStartInThePast() {
        Instant past = Instant.now().minusSeconds(3600);
        assertNotNull(CreateTriggerHandler.buildTrigger(request(ScheduleEntry.builder()
                .type(ScheduleEntry.ScheduleType.SIMPLE).interval(Duration.ofMinutes(5)).build()).startAt(past).build()));
        assertNotNull(CreateTriggerHandler.buildTrigger(request(ScheduleEntry.builder()
                .type(ScheduleEntry.ScheduleType.CRON).cronExpression("0 0 17 ? * THU").build()).startAt(past).build()));
    }
}
