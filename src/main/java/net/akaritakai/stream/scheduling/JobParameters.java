package net.akaritakai.stream.scheduling;

import org.apache.commons.text.StringSubstitutor;
import org.apache.commons.text.lookup.StringLookup;
import org.apache.commons.text.lookup.StringLookupFactory;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Expands {@code ${...}} references in a job's parameters when it runs, e.g.
 * {@code streamName = ${localStorage:nextEpisode}}. Available lookups:
 * <ul>
 *   <li>{@code localStorage:name} - a persistent variable (the dashboard's Variables, scripts' localStorage)</li>
 *   <li>{@code date:pattern} - the current server time, e.g. {@code ${date:yyyy-MM-dd}}</li>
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

    private JobParameters() {
    }

    /**
     * Expands every String value of data in place; keys and other values are left alone. variables is
     * only read when a value refers to localStorage.
     *
     * @throws IllegalArgumentException naming the parameter, when a reference can't be resolved
     */
    public static void expand(Map<String, Object> data, Supplier<? extends Map<String, ?>> variables) {
        StringSubstitutor substitutor = null;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (!(entry.getValue() instanceof String value) || !value.contains("$")) {
                continue;
            }
            if (substitutor == null) {
                substitutor = substitutor(variables);
            }
            try {
                entry.setValue(substitutor.replace(value));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Job parameter " + entry.getKey() + ": " + reason(e), e);
            }
        }
    }

    /**
     * Expands text as a job parameter value is expanded: scripts' {@code interpolate}. variables is only
     * read when text refers to localStorage.
     *
     * @throws IllegalArgumentException when a reference can't be resolved
     */
    public static String interpolate(String text, Supplier<? extends Map<String, ?>> variables) {
        return interpolate(text, variables, null);
    }

    /**
     * As {@link #interpolate(String, Supplier)}, also resolving references without a lookup name
     * ({@code ${place}}) from values, when it isn't null. Values are used as they are, not expanded again.
     */
    public static String interpolate(String text, Supplier<? extends Map<String, ?>> variables,
                                     Map<String, ?> values) {
        if (text == null || !text.contains("$")) {
            return text;
        }
        StringLookup bare = values == null ? null : name -> {
            Object value = values.get(name);
            return value == null ? null : String.valueOf(value);
        };
        try {
            return substitutor(variables, bare).replace(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(reason(e), e);
        }
    }

    /** The library's message without its "(enableSubstitutionInVariables=true)" note, which means nothing to the reader. */
    private static String reason(IllegalArgumentException e) {
        return String.valueOf(e.getMessage()).replaceFirst(" \\(enableSubstitutionInVariables=\\w+\\)", "");
    }

    static StringSubstitutor substitutor(Supplier<? extends Map<String, ?>> variables) {
        return substitutor(variables, null);
    }

    /** bare resolves references without a lookup name; null leaves them unresolvable, as for job parameters. */
    private static StringSubstitutor substitutor(Supplier<? extends Map<String, ?>> variables, StringLookup bare) {
        Supplier<? extends Map<String, ?>> store = memoize(variables);
        StringLookup localStorage = name -> {
            Object value = store.get().get(name);
            return value == null ? null : String.valueOf(value);
        };
        StringLookupFactory lookups = StringLookupFactory.INSTANCE;
        StringLookup interpolator = lookups.interpolatorStringLookup(Map.of(
                LOCAL_STORAGE, localStorage,
                StringLookupFactory.KEY_DATE, lookups.dateStringLookup(),
                StringLookupFactory.KEY_URL_ENCODER, lookups.urlEncoderStringLookup(),
                StringLookupFactory.KEY_URL_DECODER, lookups.urlDecoderStringLookup(),
                StringLookupFactory.KEY_BASE64_ENCODER, lookups.base64EncoderStringLookup(),
                StringLookupFactory.KEY_BASE64_DECODER, lookups.base64DecoderStringLookup()),
                bare, false);
        return new StringSubstitutor(interpolator)
                .setEnableUndefinedVariableException(true)
                .setEnableSubstitutionInVariables(true)
                .setDisableSubstitutionInValues(true);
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
