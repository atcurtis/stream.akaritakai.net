package net.akaritakai.stream.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.LoggingEvent;
import net.akaritakai.stream.UnitTests;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** %levelColour(...) colours every line of what it wraps by the event's level. */
@Category(UnitTests.class)
public class LevelColourConverterTest {
    private static final String ESC = "\u001b[";
    private static final String RESET = ESC + "0;39m";

    private Logger logger;
    private PatternLayout layout;

    @Before
    public void setUp() {
        LoggerContext context = new LoggerContext();
        logger = context.getLogger("test");
        layout = LevelColourConverter.patternLayout(context, "%levelColour(%-5level - %msg%n%ex)");
    }

    private String layOut(Level level, String message, Throwable thrown) {
        return layout.doLayout(new LoggingEvent("test", logger, level, message, thrown, null));
    }

    private static String coloured(String code, String line) {
        return ESC + code + "m" + line + RESET + "\n";
    }

    @Test
    public void eachLevelGetsItsColourAndInfoStaysPlain() {
        assertEquals(coloured("91", "ERROR - failed"), layOut(Level.ERROR, "failed", null));
        assertEquals(coloured("93", "WARN  - hmm"), layOut(Level.WARN, "hmm", null));
        assertEquals(coloured("36", "DEBUG - detail"), layOut(Level.DEBUG, "detail", null));
        assertEquals(coloured("90", "TRACE - noise"), layOut(Level.TRACE, "noise", null));
        assertEquals("INFO  - fine\n", layOut(Level.INFO, "fine", null));
    }

    @Test
    public void everyLineOfAMultiLineMessageIsColoured() {
        assertEquals(coloured("93", "WARN  - one") + coloured("93", "two"), layOut(Level.WARN, "one\ntwo", null));
    }

    @Test
    public void everyLineOfTheStackTraceIsColouredAndItAppearsOnce() {
        String text = layOut(Level.ERROR, "boom", new IllegalStateException("bad state"));
        String[] lines = text.split("\n");
        assertTrue(text, lines.length > 2);
        assertEquals(ESC + "91mERROR - boom" + RESET, lines[0]);
        assertEquals(ESC + "91mjava.lang.IllegalStateException: bad state" + RESET, lines[1]);
        for (String line : lines) {
            assertTrue(line, line.isEmpty() || line.startsWith(ESC + "91m") && line.endsWith(RESET));
        }
        // %ex inside %levelColour handles the exception, so logback doesn't add a second, plain copy.
        assertEquals(text, 1, text.split("IllegalStateException: bad state", -1).length - 1);
        assertTrue(text.endsWith("\n"));
    }

    @Test
    public void emptyLinesAndWindowsLineEndsAreKept() {
        assertEquals(ESC + "91mERROR - a" + RESET + "\r\n\n" + coloured("91", "b"),
                layOut(Level.ERROR, "a\r\n\nb", null));
    }
}
