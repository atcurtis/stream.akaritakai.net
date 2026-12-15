package net.akaritakai.stream.scheduling;

import org.quartz.CalendarIntervalTrigger;
import org.quartz.CronTrigger;
import org.quartz.JobExecutionContext;
import org.quartz.Trigger;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * Reads a time as epoch milliseconds: StreamPlay's startAt, and the {@code epochTime} lookup. It may be
 * <ul>
 *   <li>a 24-hour time of day, 17:00 or 17:00:30: the next one, counting from due, in zone. It lasts as long as
 *   its precision, so 17:00 is today until 17:01, and 17:00:30 until 17:00:31</li>
 *   <li>a duration from now, such as PT5M</li>
 *   <li>epoch milliseconds, which are left as they are</li>
 * </ul>
 */
public record EpochTime(Instant due, ZoneId zone) {
    private static final Pattern TIME_OF_DAY = Pattern.compile("\\d{1,2}:\\d{2}(:\\d{2})?");
    private static final DateTimeFormatter TIME_OF_DAY_FORMAT = DateTimeFormatter.ofPattern("H:mm[:ss]");
    private static final Pattern DURATION = Pattern.compile("[+-]?[Pp].*");

    /** Times of day count from now, in the server's time zone. */
    public static EpochTime now() {
        return new EpochTime(Instant.now(), ZoneId.systemDefault());
    }

    /**
     * Times of day count from when the run was due, as the clock is already a little past that, in the time zone
     * of the trigger's schedule, or the server's when it has none.
     */
    public static EpochTime of(JobExecutionContext context) {
        Date due = context.getScheduledFireTime();
        return new EpochTime(due == null ? Instant.now() : due.toInstant(), timeZone(context.getTrigger()));
    }

    private static ZoneId timeZone(Trigger trigger) {
        TimeZone zone = switch (trigger) {
            case CronTrigger cron -> cron.getTimeZone();
            case CalendarIntervalTrigger interval -> interval.getTimeZone();
            case null, default -> null;
        };
        return zone == null ? ZoneId.systemDefault() : zone.toZoneId();
    }

    /** @throws IllegalArgumentException saying what value may be, when it can't be read */
    public long parse(String value) {
        String time = value.trim();
        try {
            if (TIME_OF_DAY.matcher(time).matches()) {
                ZonedDateTime from = due.atZone(zone);
                ZonedDateTime next = from.with(LocalTime.parse(time, TIME_OF_DAY_FORMAT));
                ChronoUnit precision = time.indexOf(':') == time.lastIndexOf(':') ? ChronoUnit.MINUTES : ChronoUnit.SECONDS;
                if (next.isBefore(from.truncatedTo(precision))) {
                    next = next.plusDays(1);
                }
                return next.toInstant().toEpochMilli();
            }
            if (DURATION.matcher(time).matches()) {
                return Instant.now().plus(Duration.parse(time)).toEpochMilli();
            }
            return Long.parseLong(time);
        } catch (DateTimeException | ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("\"" + value + "\" is not a 24-hour time of day (17:00 or 17:00:30),"
                    + " a duration from now (PT5M) or epoch milliseconds", e);
        }
    }
}
