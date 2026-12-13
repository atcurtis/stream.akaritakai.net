package net.akaritakai.stream.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.nio.charset.StandardCharsets;
import net.akaritakai.stream.UnitTests;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** The dashboard log's encoder colours every line of an event by the event's level. */
@Category(UnitTests.class)
public class LevelColourEncoderTest {
    private static final String ESC = "\u001b";

    private LoggerContext context;
    private Logger logger;
    private LevelColourEncoder encoder;

    @Before
    public void setUp() {
        context = new LoggerContext();
        logger = context.getLogger("test");
        encoder = new LevelColourEncoder();
        encoder.setContext(context);
        encoder.setPattern("%-5level - %msg%n");
        encoder.start();
    }

    private String encode(Level level, String message, Throwable thrown) {
        LoggingEvent event = new LoggingEvent("test", logger, level, message, thrown, null);
        return new String(encoder.encode(event), StandardCharsets.UTF_8);
    }

    private static String coloured(String code, String line) {
        return ESC + "[" + code + "m" + line + ESC + "[0m\n";
    }

    @Test
    public void eachLevelGetsItsColourAndInfoStaysPlain() {
        assertEquals(coloured("91", "ERROR - failed"), encode(Level.ERROR, "failed", null));
        assertEquals(coloured("93", "WARN  - hmm"), encode(Level.WARN, "hmm", null));
        assertEquals(coloured("36", "DEBUG - detail"), encode(Level.DEBUG, "detail", null));
        assertEquals(coloured("90", "TRACE - noise"), encode(Level.TRACE, "noise", null));
        assertEquals("INFO  - fine\n", encode(Level.INFO, "fine", null));
    }

    @Test
    public void everyLineOfAMultiLineMessageIsColoured() {
        assertEquals(coloured("93", "WARN  - one") + coloured("93", "two"), encode(Level.WARN, "one\ntwo", null));
    }

    @Test
    public void everyLineOfAStackTraceIsColoured() {
        String text = encode(Level.ERROR, "boom", new IllegalStateException("bad state"));
        String[] lines = text.split("\n");
        assertTrue(text, lines.length > 2);
        assertEquals(ESC + "[91mERROR - boom" + ESC + "[0m", lines[0]);
        assertEquals(ESC + "[91mjava.lang.IllegalStateException: bad state" + ESC + "[0m", lines[1]);
        for (String line : lines) {
            assertTrue(line, line.isEmpty() || line.startsWith(ESC + "[91m") && line.endsWith(ESC + "[0m"));
        }
        assertTrue(text.endsWith("\n"));
    }

    @Test
    public void emptyLinesAndWindowsLineEndsAreKept() {
        assertEquals(ESC + "[91mERROR - a" + ESC + "[0m\r\n\n" + coloured("91", "b"),
                encode(Level.ERROR, "a\r\n\nb", null));
    }
}
