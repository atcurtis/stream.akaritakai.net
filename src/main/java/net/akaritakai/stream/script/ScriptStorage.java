package net.akaritakai.stream.script;

import net.akaritakai.stream.scheduling.VariableCodec;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One script run's view of the state store, behind its {@code localStorage}; the Storage API itself is the
 * JavaScript in {@code storage.js}. Values are read as text and written as text, keeping number and boolean
 * variables typed. {@link #clear()} deletes only the keys this run has passed to getItem, setItem or
 * removeItem, so a script can never wipe variables it didn't mention.
 */
public final class ScriptStorage {
    private final Map<String, Object> state;
    private final Logger log;
    private final Set<String> accessed = Collections.synchronizedSet(new LinkedHashSet<>());

    public ScriptStorage(Map<String, Object> state, Logger log) {
        this.state = state;
        this.log = log;
    }

    /** The variable as text, or null if it doesn't exist or can't be read. Counts as access. */
    public String getItem(String key) {
        accessed.add(key);
        return peek(key);
    }

    /** As getItem, without counting as access: for listing properties. */
    public String peek(String key) {
        Object value;
        try {
            value = state.get(key);
        } catch (RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.warn("localStorage could not read '{}': {}", key, cause.toString());
            return null;
        }
        return value == null ? null : VariableCodec.describe(key, value).getValue();
    }

    /** Stores the text, keeping the variable's number or boolean type when the text fits. Counts as access. */
    public void setItem(String key, String value) {
        accessed.add(key);
        Object current;
        try {
            current = state.get(key);
        } catch (RuntimeException e) {
            current = null;
        }
        state.put(key, VariableCodec.keepType(current, value));
    }

    /** Deletes the variable, if it exists. Counts as access. */
    public void removeItem(String key) {
        accessed.add(key);
        state.remove(key);
    }

    /** Deletes the variables this run has accessed, and no others. */
    public void clear() {
        List<String> keys;
        synchronized (accessed) {
            keys = new ArrayList<>(accessed);
        }
        keys.forEach(state::remove);
    }

    public boolean contains(String key) {
        return state.containsKey(key);
    }

    /** Every variable name, sorted. */
    public String[] keys() {
        return state.keySet().stream().sorted().toArray(String[]::new);
    }

    public int length() {
        return state.size();
    }
}
