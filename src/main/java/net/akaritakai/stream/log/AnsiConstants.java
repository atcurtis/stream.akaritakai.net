package net.akaritakai.stream.log;

import ch.qos.logback.core.pattern.color.ANSIConstants;

/** Logback's ANSI codes, with the bright foreground colours it lacks. */
public class AnsiConstants extends ANSIConstants {
    public static final String BRIGHT_BLACK_FG = "90";
    public static final String BRIGHT_RED_FG = "91";
    public static final String BRIGHT_YELLOW_FG = "93";
}
