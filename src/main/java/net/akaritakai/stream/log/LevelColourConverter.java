package net.akaritakai.stream.log;

import static net.akaritakai.stream.log.AnsiConstants.BRIGHT_BLACK_FG;
import static net.akaritakai.stream.log.AnsiConstants.BRIGHT_RED_FG;
import static net.akaritakai.stream.log.AnsiConstants.BRIGHT_YELLOW_FG;
import static net.akaritakai.stream.log.AnsiConstants.CYAN_FG;
import static net.akaritakai.stream.log.AnsiConstants.DEFAULT_FG;
import static net.akaritakai.stream.log.AnsiConstants.ESC_END;
import static net.akaritakai.stream.log.AnsiConstants.ESC_START;
import static net.akaritakai.stream.log.AnsiConstants.RESET;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Context;
import ch.qos.logback.core.pattern.color.ForegroundCompositeConverterBase;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code %levelColour(...)}: colours what it wraps by the event's level, for the dashboard's log viewer: errors red,
 * warnings yellow, debug cyan, trace grey, and info left plain. Logback's {@code %highlight} colours the whole event
 * once, but the viewer reads colours one line at a time, so this colours every line. Put {@code %ex} inside it to
 * colour stack traces too; logback then doesn't add its own, uncoloured copy.
 */
public class LevelColourConverter extends ForegroundCompositeConverterBase<ILoggingEvent> {
    public static final String CONVERSION_WORD = "levelColour";

    private static final String SET_DEFAULT_COLOR = ESC_START + RESET + DEFAULT_FG + ESC_END;
    private static final Pattern LINE = Pattern.compile("([^\r\n]*)(\r?\n|$)");

    /** A started pattern layout on which the pattern may use {@code %levelColour(...)}. */
    public static PatternLayout patternLayout(Context context, String pattern) {
        PatternLayout layout = new PatternLayout();
        layout.getInstanceConverterMap().put(CONVERSION_WORD, LevelColourConverter::new);
        layout.setContext(context);
        layout.setPattern(pattern);
        layout.start();
        return layout;
    }

    /** The level's colour code, or null for none. */
    @Override
    protected String getForegroundColorCode(ILoggingEvent event) {
        return switch (event.getLevel().toInt()) {
            case Level.ERROR_INT -> BRIGHT_RED_FG;
            case Level.WARN_INT -> BRIGHT_YELLOW_FG;
            case Level.DEBUG_INT -> CYAN_FG;
            case Level.TRACE_INT -> BRIGHT_BLACK_FG;
            default -> null;
        };
    }

    @Override
    protected String transform(ILoggingEvent event, String in) {
        String code = getForegroundColorCode(event);
        if (code == null) {
            return in;
        }
        StringBuilder out = new StringBuilder(in.length() + 64);
        Matcher line = LINE.matcher(in);
        while (line.find() && !(line.group(1).isEmpty() && line.group(2).isEmpty())) {
            if (!line.group(1).isEmpty()) {
                out.append(ESC_START).append(code).append(ESC_END).append(line.group(1)).append(SET_DEFAULT_COLOR);
            }
            out.append(line.group(2));
        }
        return out.toString();
    }
}
