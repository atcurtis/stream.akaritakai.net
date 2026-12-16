package net.akaritakai.stream.scheduling;

import org.apache.commons.text.StringSubstitutor;
import org.apache.commons.text.lookup.StringLookup;
import org.apache.commons.text.lookup.StringLookupFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;

/**
 * Expands {@code ${...}} references in a job's parameters when it runs, e.g.
 * {@code streamName = ${localStorage:nextEpisode}}. Available lookups:
 * <ul>
 *   <li>{@code localStorage:name} - a persistent variable (the dashboard's Variables, scripts' localStorage)</li>
 *   <li>{@code date:pattern} - the current server time, e.g. {@code ${date:yyyy-MM-dd}}</li>
 *   <li>{@code epochTime:time} - a time as epoch milliseconds: a time of day, {@code ${epochTime:17:00}}, the
 *   next one from when the job's trigger was due, in the trigger's time zone (for scripts, from now, in the
 *   server's); a duration from now, {@code ${epochTime:PT5M}}; or epoch milliseconds, unchanged. See
 *   {@link EpochTime}. A duration before now needs a space, {@code ${epochTime: -PT5M}}, as {@code :-} starts
 *   a default</li>
 *   <li>{@code durationMillis:duration} - an ISO-8601 duration, {@code ${durationMillis:PT1M30S}}, as
 *   milliseconds; or milliseconds, unchanged. A negative one needs the same space</li>
 *   <li>{@code urlEncoder:text}, {@code urlDecoder:text}, {@code base64Encoder:text}, {@code base64Decoder:text}</li>
 * </ul>
 * Lookup names ignore case and nest ({@code ${urlEncoder:${localStorage:title}}}); {@code ${name:-default}}
 * gives a default and {@code $${...}} a literal {@code ${...}}. A reference that can't be resolved and has
 * no default is an error. Values are used as they are: a variable holding {@code ${...}} isn't expanded
 * again. Other commons-text lookups (env, sys, file, script, dns, url...) are deliberately not available,
 * so editing a trigger can't read files or the server's environment.
 */
public final class JobParameters {
    public static final String LOCAL_STORAGE = "localStorage";
    /** Only for scripts' interpolate. */
    public static final String JOB = "job";
    public static final String EPOCH_TIME = "epochTime";
    public static final String DURATION_MILLIS = "durationMillis";
    private static final Pattern DURATION = Pattern.compile("[+-]?[Pp].*");

    private JobParameters() {
    }

    /** As {@link #expand(Map, Supplier, EpochTime)}, with times of day counting from now. */
    public static void expand(Map<String, Object> data, Supplier<? extends Map<String, ?>> variables) {
        expand(data, variables, EpochTime.now());
    }

    /**
     * Expands every String value of data in place; keys and other values are left alone. variables is
     * only read when a value refers to localStorage. epochTime is what times of day count from.
     *
     * @throws IllegalArgumentException naming the parameter, when a reference can't be resolved
     */
    public static void expand(Map<String, Object> data, Supplier<? extends Map<String, ?>> variables,
                              EpochTime epochTime) {
        StringSubstitutor substitutor = null;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (!(entry.getValue() instanceof String value) || !value.contains("$")) {
                continue;
            }
            if (substitutor == null) {
                substitutor = substitutor(variables, null, null, epochTime);
            }
            try {
                entry.setValue(substitutor.replace(value));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Job parameter " + entry.getKey() + ": " + reason(e), e);
            }
        }
    }

    /** Text that {@link #expand} turns back into value, whatever value contains. */
    public static String escape(String value) {
        if (!value.contains("${")) {
            return value;
        }
        // $${ isn't enough: it stays as it is when there is no matching }. A - after the : would start a default.
        return "${" + StringLookupFactory.KEY_URL_DECODER + ":"
                + URLEncoder.encode(value, StandardCharsets.UTF_8).replace("-", "%2D") + "}";
    }

    /**
     * Expands text as a job parameter value is expanded: scripts' {@code interpolate}. variables is only
     * read when text refers to localStorage.
     *
     * @throws IllegalArgumentException when a reference can't be resolved
     */
    public static String interpolate(String text, Supplier<? extends Map<String, ?>> variables) {
        return interpolate(text, variables, null, null);
    }

    /**
     * As {@link #interpolate(String, Supplier)}, also resolving references without a lookup name
     * ({@code ${place}}) from values, and {@code ${job:name}} from jobData, when they aren't null. Values are
     * used as they are, not expanded again. Parameters themselves have no job lookup, so that one can't refer
     * to another.
     */
    public static String interpolate(String text, Supplier<? extends Map<String, ?>> variables,
                                     Map<String, ?> values, Map<String, ?> jobData) {
        if (text == null || !text.contains("$")) {
            return text;
        }
        try {
            return substitutor(variables, mapLookup(values), mapLookup(jobData), EpochTime.now()).replace(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(reason(e), e);
        }
    }

    /** The library's message without its "(enableSubstitutionInVariables=true)" note, which means nothing to the reader. */
    private static String reason(IllegalArgumentException e) {
        return String.valueOf(e.getMessage()).replaceFirst(" \\(enableSubstitutionInVariables=\\w+\\)", "");
    }

    /** Looks names up in values, as text; null when values is null. */
    private static StringLookup mapLookup(Map<String, ?> values) {
        return values == null ? null : name -> {
            Object value = values.get(name);
            return value == null ? null : String.valueOf(value);
        };
    }

    /**
     * bare resolves references without a lookup name, and job those to the job lookup; null leaves them
     * unresolvable, as for job parameters.
     */
    private static StringSubstitutor substitutor(Supplier<? extends Map<String, ?>> variables, StringLookup bare,
                                                 StringLookup job, EpochTime epochTime) {
        Supplier<? extends Map<String, ?>> store = memoize(variables);
        StringLookup localStorage = name -> {
            Object value = store.get().get(name);
            return value == null ? null : String.valueOf(value);
        };
        StringLookupFactory lookups = StringLookupFactory.INSTANCE;
        Map<String, StringLookup> named = new HashMap<>(Map.of(
                LOCAL_STORAGE, localStorage,
                EPOCH_TIME, millisLookup(EPOCH_TIME, epochTime::parse),
                DURATION_MILLIS, millisLookup(DURATION_MILLIS, JobParameters::durationMillis),
                StringLookupFactory.KEY_DATE, lookups.dateStringLookup(),
                StringLookupFactory.KEY_URL_ENCODER, lookups.urlEncoderStringLookup(),
                StringLookupFactory.KEY_URL_DECODER, lookups.urlDecoderStringLookup(),
                StringLookupFactory.KEY_BASE64_ENCODER, lookups.base64EncoderStringLookup(),
                StringLookupFactory.KEY_BASE64_DECODER, lookups.base64DecoderStringLookup()));
        if (job != null) {
            named.put(JOB, job);
        }
        return new StringSubstitutor(lookups.interpolatorStringLookup(named, bare, false))
                .setEnableUndefinedVariableException(true)
                .setEnableSubstitutionInVariables(true)
                .setDisableSubstitutionInValues(true);
    }

    /**
     * Reads an ISO-8601 duration, such as PT1M30S, or a number of milliseconds, as milliseconds.
     *
     * @throws IllegalArgumentException saying what value may be, when it can't be read
     */
    public static long durationMillis(String value) {
        String duration = value.trim();
        try {
            return DURATION.matcher(duration).matches()
                    ? Duration.parse(duration).toMillis() : Long.parseLong(duration);
        } catch (DateTimeException | ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("\"" + value + "\" is not a duration (PT1M30S) or milliseconds", e);
        }
    }

    /** A lookup giving parser's result, naming the lookup in its errors. */
    private static StringLookup millisLookup(String name, ToLongFunction<String> parser) {
        return value -> {
            try {
                return String.valueOf(parser.applyAsLong(value));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(name + " " + e.getMessage(), e);
            }
        };
    }

    private static <T> Supplier<T> memoize(Supplier<T> supplier) {
        return new Supplier<>() {
            private T value;
            private boolean loaded;

            @Override
            public synchronized T get() {
                if (!loaded) {
                    value = supplier.get();
                    loaded = true;
                }
                return value;
            }
        };
    }
}
