package net.akaritakai.stream.log;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pattern encoder that colours each event by its level with ANSI codes, for the dashboard's log viewer: errors
 * red, warnings yellow, debug cyan, trace grey, and info left plain. The viewer reads colours one line at a time, so
 * every line of the event gets the code, including the lines of a stack trace.
 */
public class LevelColourEncoder extends PatternLayoutEncoder {
    private static final String ESC = "\u001b[";
    private static final String RESET = ESC + "0m";
    private static final Pattern LINE = Pattern.compile("([^\r\n]*)(\r?\n|$)");

    @Override
    public byte[] encode(ILoggingEvent event) {
        String text = colour(layout.doLayout(event), event.getLevel());
        Charset charset = getCharset();
        return text.getBytes(charset == null ? StandardCharsets.UTF_8 : charset);
    }

    private static String code(Level level) {
        return switch (level.toInt()) {
            case Level.ERROR_INT -> "91"; // bright red
            case Level.WARN_INT -> "93"; // bright yellow
            case Level.DEBUG_INT -> "36"; // cyan
            case Level.TRACE_INT -> "90"; // grey
            default -> null;
        };
    }

    static String colour(String text, Level level) {
        String code = code(level);
        if (code == null) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 64);
        Matcher line = LINE.matcher(text);
        while (line.find() && !(line.group(1).isEmpty() && line.group(2).isEmpty())) {
            if (!line.group(1).isEmpty()) {
                out.append(ESC).append(code).append('m').append(line.group(1)).append(RESET);
            }
            out.append(line.group(2));
        }
        return out.toString();
    }
}
