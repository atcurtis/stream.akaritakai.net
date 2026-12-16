package net.akaritakai.stream.config;

import net.akaritakai.stream.UnitTests;
import net.sourceforge.argparse4j.ArgumentParsers;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class InstantArgumentTypeTest {
    private final InstantArgumentType type = InstantArgumentType.SINGLETON;

    private Instant parse(String value) throws ArgumentParserException {
        return type.convert(null, null, value);
    }

    @Test
    public void worksAsAnOption() throws Exception {
        ArgumentParser parser = ArgumentParsers.newFor("test").build();
        parser.addArgument("--startAt").dest("startAt").type(type);
        Options options = new Options();
        parser.parseArgs(new String[]{"--startAt", "2027-01-01T19:00:00Z"}, options);
        assertEquals(Instant.parse("2027-01-01T19:00:00Z"), options.startAt);
    }

    @Test
    public void acceptsDatesWithATimeZone() throws Exception {
        assertEquals(Instant.parse("2027-01-01T19:00:00Z"), parse("2027-01-01T19:00:00Z"));
        assertEquals(Instant.parse("2027-01-02T03:00:00Z"), parse("2027-01-01T19:00:00-08:00"));
    }

    @Test
    public void acceptsTheNextTimeOfDay() throws Exception {
        Instant before = Instant.now();
        Instant time = parse("19:00");
        assertEquals(LocalTime.of(19, 0), time.atZone(ZoneId.systemDefault()).toLocalTime());
        // 19:00 is still today's until 19:01, and a day can be 25 hours long.
        assertFalse(time.isBefore(before.minus(Duration.ofMinutes(1))));
        assertTrue(time.isBefore(before.plus(Duration.ofHours(25))));
    }

    @Test
    public void acceptsADurationFromNow() throws Exception {
        Instant before = Instant.now().minusMillis(1);
        Instant time = parse("PT5M");
        assertFalse(time.isBefore(before.plus(Duration.ofMinutes(5))));
        assertFalse(time.isAfter(Instant.now().plus(Duration.ofMinutes(5))));
    }

    @Test
    public void rejectsAnythingElse() {
        // A number would be epoch milliseconds elsewhere, but here it is more likely meant as a delay in seconds.
        for (String value : new String[]{"soon", "30", "25:00", "2027-01-01", "2027-01-01T19:00:00", ""}) {
            ArgumentParserException e = assertThrows(value, ArgumentParserException.class, () -> parse(value));
            assertTrue(e.getMessage(), e.getMessage().contains("\"" + value + "\""));
        }
    }
}
