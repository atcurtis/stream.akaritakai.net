package net.akaritakai.stream.config;

import net.akaritakai.stream.scheduling.EpochTime;
import net.sourceforge.argparse4j.inf.Argument;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import net.sourceforge.argparse4j.inf.ArgumentType;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Reads a command-line time: the next time of day such as {@code 19:00}, in this computer's time zone; a duration from
 * now such as {@code PT5M}; or a date and time with its time zone, such as {@code 2027-01-01T19:00:00Z}. argparse4j
 * can't build an {@link Instant} by itself, as it has no String constructor or valueOf.
 */
public final class InstantArgumentType implements ArgumentType<Instant> {
    public static final InstantArgumentType SINGLETON = new InstantArgumentType();

    private static final Pattern NUMBER = Pattern.compile("\\s*[+-]?\\d+\\s*");

    private InstantArgumentType() {
    }

    @Override
    public Instant convert(ArgumentParser parser, Argument arg, String value) throws ArgumentParserException {
        try {
            if (value.indexOf('T') > 0 && Character.isDigit(value.charAt(0))) {
                return Instant.parse(value);
            }
            // EpochTime takes a number as epoch milliseconds, but here it is more likely meant as a delay in seconds.
            if (!NUMBER.matcher(value).matches()) {
                return Instant.ofEpochMilli(EpochTime.now().parse(value));
            }
        } catch (DateTimeParseException | IllegalArgumentException e) {
            throw invalid(value, e, parser);
        }
        throw invalid(value, null, parser);
    }

    private static ArgumentParserException invalid(String value, Exception cause, ArgumentParser parser) {
        return new ArgumentParserException("\"" + value + "\" is not a time: give a 24-hour time of day (19:00),"
                + " a duration from now (PT5M), or a date and time with its time zone (2027-01-01T19:00:00Z)", cause, parser);
    }
}
