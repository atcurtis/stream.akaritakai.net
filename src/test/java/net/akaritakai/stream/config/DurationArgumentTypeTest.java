package net.akaritakai.stream.config;

import net.akaritakai.stream.UnitTests;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.time.Duration;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class DurationArgumentTypeTest {
    private final DurationArgumentType type = new DurationArgumentType();

    private Duration parse(String value) throws ArgumentParserException {
        return type.convert(null, null, value);
    }

    @Test
    public void acceptsIsoDurations() throws Exception {
        assertEquals(Duration.ofSeconds(5), parse("PT5S"));
        assertEquals(Duration.ofMinutes(90), parse("PT1H30M"));
    }

    @Test
    public void acceptsSeconds() throws Exception {
        assertEquals(Duration.ofSeconds(30), parse("30"));
        assertEquals(Duration.ofMillis(2_500), parse("2.5"));
    }

    @Test
    public void rejectsAnythingElse() {
        ArgumentParserException e = assertThrows(ArgumentParserException.class, () -> parse("soon"));
        assertTrue(e.getMessage(), e.getMessage().contains("soon"));
    }
}
