package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TriggerEntry;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;

import java.util.TimeZone;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class TriggerEntryMappingTest {

    @Test
    public void cronTriggerMapsExpressionAndZone() {
        Trigger t = TriggerBuilder.newTrigger().withIdentity("c1").forJob("j")
                .withSchedule(CronScheduleBuilder.cronSchedule("0 0 17 ? * THU")
                        .inTimeZone(TimeZone.getTimeZone("America/Los_Angeles")))
                .build();
        TriggerEntry e = ScheduleManager.triggerEntry(t, Trigger.TriggerState.PAUSED);
        assertEquals("CRON", e.getScheduleType());
        assertEquals("0 0 17 ? * THU", e.getCronExpression());
        assertEquals("America/Los_Angeles", e.getTimeZone());
        assertEquals("PAUSED", e.getState());
        assertNull(e.getRepeatInterval());
    }

    @Test
    public void simpleTriggerMapsRepeat() {
        Trigger t = TriggerBuilder.newTrigger().withIdentity("s1").forJob("j")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule().withIntervalInSeconds(30).withRepeatCount(4))
                .build();
        TriggerEntry e = ScheduleManager.triggerEntry(t, Trigger.TriggerState.NORMAL);
        assertEquals("SIMPLE", e.getScheduleType());
        assertEquals(Long.valueOf(30_000L), e.getRepeatInterval());
        assertEquals(Integer.valueOf(4), e.getRepeatCount());
        assertEquals(Integer.valueOf(0), e.getTimesTriggered());
        assertEquals("NORMAL", e.getState());
        assertNull(e.getCronExpression());
    }

    @Test
    public void calendarIntervalMapsUnit() {
        Trigger t = TriggerBuilder.newTrigger().withIdentity("ci1").forJob("j")
                .withSchedule(CalendarIntervalScheduleBuilder.calendarIntervalSchedule().withIntervalInWeeks(2)
                        .inTimeZone(TimeZone.getTimeZone("America/Los_Angeles")))
                .build();
        TriggerEntry e = ScheduleManager.triggerEntry(t, Trigger.TriggerState.NORMAL);
        assertEquals("CALENDAR", e.getScheduleType());
        assertEquals(Integer.valueOf(2), e.getRepeatIntervalValue());
        assertEquals("WEEK", e.getRepeatIntervalUnit());
        assertEquals("America/Los_Angeles", e.getTimeZone());
    }
}
