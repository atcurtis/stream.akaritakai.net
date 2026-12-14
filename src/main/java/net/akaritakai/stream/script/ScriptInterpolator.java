package net.akaritakai.stream.script;

import io.vertx.core.json.JsonObject;
import net.akaritakai.stream.scheduling.JobParameters;

import java.util.Map;

/**
 * Expands {@code ${...}} references for scripts exactly as job parameter values are expanded (see
 * {@link JobParameters}), over the same variables as the script's localStorage. Bound as
 * {@code __interpolator} until stringutils.js wraps it as the script-facing {@code interpolate(text)}.
 */
public final class ScriptInterpolator {
    private final Map<String, Object> state;

    public ScriptInterpolator(Map<String, Object> state) {
        this.state = state;
    }

    /** The expanded text, or why it couldn't be expanded. */
    public static final class Result {
        private final String value;
        private final String error;

        private Result(String value, String error) {
            this.value = value;
            this.error = error;
        }

        public String getValue() {
            return value;
        }

        /** Why the text couldn't be expanded, or null when it was. */
        public String getError() {
            return error;
        }
    }

    /**
     * @param values a JSON object of text values for references without a lookup name ({@code ${place}}),
     *               or null for none
     */
    public Result interpolate(String text, String values) {
        try {
            Map<String, Object> bare = values == null ? null : new JsonObject(values).getMap();
            return new Result(JobParameters.interpolate(text, () -> state, bare), null);
        } catch (IllegalArgumentException e) {
            return new Result(null, e.getMessage());
        }
    }
}
