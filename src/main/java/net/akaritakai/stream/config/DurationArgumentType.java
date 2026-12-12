package net.akaritakai.stream.config;

import net.sourceforge.argparse4j.inf.Argument;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import net.sourceforge.argparse4j.inf.ArgumentType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;

/**
 * Reads a command-line duration: ISO-8601 such as {@code PT30S}, or a number of seconds such as {@code 30} or
 * {@code 2.5}. argparse4j can't build a {@link Duration} by itself, as it has no String constructor or valueOf.
 */
public class DurationArgumentType implements ArgumentType<Duration> {
    @Override
    public Duration convert(ArgumentParser parser, Argument arg, String value) throws ArgumentParserException {
        try {
            if (value.startsWith("P") || value.startsWith("p") || value.startsWith("-P")) {
                return Duration.parse(value);
            }
            return Duration.ofMillis(new BigDecimal(value).movePointRight(3).longValueExact());
        } catch (DateTimeParseException | NumberFormatException | ArithmeticException e) {
            throw new ArgumentParserException(
                    "\"" + value + "\" is not a duration: give seconds (30) or ISO-8601 (PT30S)", e, parser);
        }
    }
}
