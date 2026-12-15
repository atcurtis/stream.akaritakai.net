package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.CalendarIntervalScheduleBuilder;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.ScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.Assert.*;

/** How StreamPlay reads its startAt, seekTime and delay parameters. */
@Category(UnitTests.class)
public class StreamPlayJobTest {
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");
    private static final ZonedDateTime FIVE_PM = ZonedDateTime.of(2026, 7, 2, 17, 0, 0, 0, TOKYO);

    @Test
    public void aTimeOfDayEqualToTheTriggerTimeIsToday() {
        assertEquals(FIVE_PM, startAt(cron(TOKYO), FIVE_PM, "17:00"));
    }

    @Test
    public void aTimeOfDayAfterTheTriggerTimeIsToday() {
        assertEquals(FIVE_PM.plusMinutes(5).plusSeconds(30), startAt(cron(TOKYO), FIVE_PM, "17:05:30"));
    }

    @Test
    public void aTimeOfDayBeforeTheTriggerTimeIsTomorrow() {
        assertEquals(FIVE_PM.plusDays(1).withHour(9).withMinute(30), startAt(cron(TOKYO), FIVE_PM, "09:30"));
    }

    @Test
    public void aTimeWithoutSecondsIsTodayUntilItsMinuteEnds() {
        assertEquals(FIVE_PM, startAt(cron(TOKYO), FIVE_PM.plusSeconds(59).plusNanos(999_000_000), "17:00"));
        assertEquals(FIVE_PM.plusDays(1), startAt(cron(TOKYO), FIVE_PM.plusMinutes(1), "17:00"));
    }

    @Test
    public void aTimeWithSecondsIsTodayUntilItsSecondEnds() {
        assertEquals(FIVE_PM, startAt(cron(TOKYO), FIVE_PM.plusNanos(999_000_000), "17:00:00"));
        assertEquals(FIVE_PM.plusDays(1), startAt(cron(TOKYO), FIVE_PM.plusSeconds(1), "17:00:00"));
    }

    @Test
    public void theHourMayHaveOneDigit() {
        assertEquals(FIVE_PM.plusDays(1).withHour(9).withMinute(30), startAt(cron(TOKYO), FIVE_PM, "9:30"));
    }

    @Test
    public void aCalendarIntervalTriggersTimeZoneIsUsed() {
        ScheduleBuilder<?> schedule = CalendarIntervalScheduleBuilder.calendarIntervalSchedule()
                .withIntervalInDays(1).inTimeZone(TimeZone.getTimeZone(TOKYO));
        assertEquals(FIVE_PM.plusHours(1), startAt(schedule, FIVE_PM, "18:00"));
    }

    @Test
    public void aTriggerWithoutATimeZoneUsesTheServers() {
        ZonedDateTime fired = FIVE_PM.withZoneSameLocal(ZoneId.systemDefault());
        long startAt = StreamPlayJob.parseTime(context(null, fired), "18:00");
        assertEquals(fired.plusHours(1).toInstant(), Instant.ofEpochMilli(startAt));
    }

    @Test
    public void aDurationCountsFromNow() {
        Instant before = Instant.now().minusMillis(1);
        Instant startAt = startAt(cron(TOKYO), FIVE_PM, "PT5M").toInstant();
        Duration wait = Duration.between(before, startAt);
        assertTrue(wait.toString(), !wait.minusMinutes(5).isNegative() && wait.compareTo(Duration.ofMinutes(6)) < 0);
    }

    @Test
    public void epochMillisecondsAreReadAsTheyAre() {
        assertEquals(1700000000000L, StreamPlayJob.parseTime(context(null, FIVE_PM), "1700000000000"));
    }

    @Test
    public void surroundingSpacesAreIgnored() {
        assertEquals(FIVE_PM, startAt(cron(TOKYO), FIVE_PM, " 17:00 "));
    }

    @Test
    public void anUnreadableValueIsRejectedWithTheAcceptedFormats() {
        for (String text : new String[]{"", "25:00", "03:45 pm", "PT", "18446744073709551615", "P99999999999999D"}) {
            IllegalArgumentException e = assertThrows(text, IllegalArgumentException.class,
                    () -> StreamPlayJob.parseTime(context(null, FIVE_PM), text));
            assertTrue(e.getMessage(), e.getMessage().contains("startAt")
                    && e.getMessage().contains("\"" + text + "\"") && e.getMessage().contains("PT5M"));
        }
    }

    @Test
    public void seekTimeAndDelayMayBeDurationsOrMilliseconds() {
        StreamStartRequest request = request(Map.of("streamName", "clip", "seekTime", "PT1M30S", "delay", "PT3S"));
        assertEquals(Duration.ofSeconds(90), request.getSeekTime());
        assertEquals(Duration.ofSeconds(3), request.getDelay());

        request = request(Map.of("streamName", "clip", "seekTime", "25000", "delay", 3000L));
        assertEquals(Duration.ofSeconds(25), request.getSeekTime());
        assertEquals(Duration.ofSeconds(3), request.getDelay());

        request = request(Map.of("streamName", "clip"));
        assertNull(request.getSeekTime());
        assertNull(request.getDelay());
    }

    @Test
    public void anUnreadableSeekTimeOrDelayIsNamedInTheError() {
        for (String name : new String[]{"seekTime", "delay"}) {
            IllegalArgumentException e = assertThrows(name, IllegalArgumentException.class,
                    () -> request(Map.of("streamName", "clip", name, "5 minutes")));
            assertTrue(e.getMessage(), e.getMessage().startsWith(name + " \"5 minutes\" is not a duration"));
        }
    }

    private static StreamStartRequest request(Map<String, ?> data) {
        JobDataMap map = new JobDataMap(data);
        return StreamPlayJob.buildRequest((JobExecutionContext) Proxy.newProxyInstance(
                StreamPlayJobTest.class.getClassLoader(), new Class<?>[]{JobExecutionContext.class},
                (proxy, method, args) -> method.getName().equals("getMergedJobDataMap") ? map : null));
    }

    private static ScheduleBuilder<?> cron(ZoneId zone) {
        return CronScheduleBuilder.cronSchedule("0 0 17 * * ?").inTimeZone(TimeZone.getTimeZone(zone));
    }

    /** What startAt {@code text} means, in Tokyo time, to a run of a trigger with this schedule, due at {@code fired}. */
    private static ZonedDateTime startAt(ScheduleBuilder<?> schedule, ZonedDateTime fired, String text) {
        return Instant.ofEpochMilli(StreamPlayJob.parseTime(context(schedule, fired), text)).atZone(TOKYO);
    }

    /** A run due at {@code fired}, and started 5 ms later; a null schedule is a simple trigger. */
    private static JobExecutionContext context(ScheduleBuilder<?> schedule, ZonedDateTime fired) {
        TriggerBuilder<Trigger> builder = TriggerBuilder.newTrigger().withIdentity("test");
        Trigger trigger = schedule == null ? builder.build() : builder.withSchedule(schedule).build();
        return (JobExecutionContext) Proxy.newProxyInstance(StreamPlayJobTest.class.getClassLoader(),
                new Class<?>[]{JobExecutionContext.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getTrigger" -> trigger;
                    case "getScheduledFireTime" -> Date.from(fired.toInstant());
                    case "getFireTime" -> Date.from(fired.toInstant().plusMillis(5));
                    default -> null;
                });
    }
}
