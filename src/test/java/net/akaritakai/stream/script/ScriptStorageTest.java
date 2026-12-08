package net.akaritakai.stream.script;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

import javax.script.ScriptEngineManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptStorageTest {
    /** A run's result and what its logger received. */
    private record Run(TaskResult result, List<ILoggingEvent> events) {
        String output() {
            assertTrue("script failed: " + result.getException(), result.isSuccess());
            return result.getOutput();
        }
    }

    /** Runs code with state standing in for the state store. */
    private static Run run(Map<String, Object> state, String code) {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), state);
        String name = "storage-" + UUID.randomUUID();
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            return new Run(manager.executeTask(TaskEntry.builder().name(name).group("test").code(code).build(), Map.of()),
                    List.copyOf(appender.list));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static String output(Map<String, Object> state, String code) {
        return run(state, code).output();
    }

    private static Map<String, Object> state(Object... pairs) {
        Map<String, Object> state = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            state.put((String) pairs[i], pairs[i + 1]);
        }
        return state;
    }

    @Test
    public void setItemThenGetItemRoundTripsAString() {
        Map<String, Object> state = state();
        assertEquals("true string", output(state,
                "localStorage.setItem('greeting', 'hello'); var v = localStorage.getItem('greeting'); "
                        + "(v === 'hello') + ' ' + typeof v"));
        assertEquals("hello", state.get("greeting"));
    }

    @Test
    public void getItemOfAMissingKeyIsNull() {
        assertEquals("true", output(state(), "localStorage.getItem('nope') === null"));
    }

    @Test
    public void storedValuesReadBackAsText() {
        Map<String, Object> state = state("n", 42L, "d", 1.5d, "b", true, "s", "text", "j", "{\"a\":1}");
        assertEquals("42|1.5|true|text|{\"a\":1}|string", output(state,
                "var s = localStorage; [s.getItem('n'), s.getItem('d'), s.getItem('b'), s.getItem('s'), s.getItem('j'), "
                        + "typeof s.getItem('n')].join('|')"));
    }

    @Test
    public void setItemStoresTextButKeepsNumberAndBooleanVariablesTyped() {
        Map<String, Object> state = state("count", 5L, "live", true, "ratio", 1.5d, "title", "old");
        output(state, "var s = localStorage; s.setItem('count', 6); s.setItem('live', false); s.setItem('ratio', 'n/a'); "
                + "s.setItem('title', 7); s.setItem('fresh', 8); s.setItem('obj', {a: 1}); s.setItem('nothing', null);");
        assertEquals(6L, state.get("count"));
        assertEquals(Boolean.FALSE, state.get("live"));
        assertEquals("n/a", state.get("ratio"));
        assertEquals("7", state.get("title"));
        assertEquals("8", state.get("fresh"));
        assertEquals("[object Object]", state.get("obj"));
        assertEquals("null", state.get("nothing"));
    }

    @Test
    public void removeItemDeletesAndIgnoresMissingKeys() {
        Map<String, Object> state = state("a", "1", "b", "2");
        output(state, "localStorage.removeItem('a'); localStorage.removeItem('missing');");
        assertEquals(Map.of("b", "2"), state);
    }

    @Test
    public void keyAndLengthListVariablesInSortedOrder() {
        Map<String, Object> state = state("b", "2", "c", "3", "a", "1");
        assertEquals("3|a|c|null|null|a", output(state,
                "var s = localStorage; [s.length, s.key(0), s.key(2), s.key(3), s.key(-1), s.key('0')].map(String).join('|')"));
    }

    @Test
    public void clearDeletesOnlyTheKeysThisRunAccessed() {
        Map<String, Object> state = state("keep", "1", "listed", "2", "read", "3", "gone", "4");
        output(state, "var s = localStorage; s.getItem('read'); s.setItem('mine', 'x'); s.removeItem('gone'); "
                + "for (var i = 0; i < s.length; i++) { s.key(i); } Object.keys(s); 'listed' in s; s.clear();");
        assertEquals(Map.of("keep", "1", "listed", "2"), state);
    }

    @Test
    public void eachRunStartsWithNothingToClear() {
        Map<String, Object> state = state("x", "1");
        output(state, "localStorage.getItem('x');");
        output(state, "localStorage.clear();");
        assertEquals(Map.of("x", "1"), state);
    }

    @Test
    public void keysStayAccessedAfterClear() {
        Map<String, Object> state = state();
        output(state, "var s = localStorage; s.setItem('a', '1'); s.clear(); s.setItem('a', '2'); s.clear();");
        assertEquals(Map.of(), state);
    }

    @Test
    public void unreadableValuesReadAsNullWithAWarning() {
        Map<String, Object> state = new HashMap<>(Map.of("fine", "ok")) {
            @Override
            public Object get(Object key) {
                if ("bad".equals(key)) {
                    throw new RuntimeException("class changed");
                }
                return super.get(key);
            }
        };
        state.put("bad", "unreadable");
        Run run = run(state, "[localStorage.getItem('bad'), localStorage.getItem('fine')].map(String).join('|')");
        assertEquals("null|ok", run.output());
        assertTrue(run.events().stream().anyMatch(e -> e.getLevel() == Level.WARN
                && e.getFormattedMessage().contains("bad") && e.getFormattedMessage().contains("class changed")));
        output(state, "localStorage.setItem('bad', 'replaced');");
        assertTrue("setItem should replace an unreadable value", state.containsValue("replaced"));
    }

    @Test
    public void propertiesReadWriteAndDeleteVariables() {
        Map<String, Object> state = state("b", "2", "a", "1", "gone", "x");
        assertEquals("bar|true|undefined|true|false|a,b,foo|function", output(state,
                "var s = localStorage; s.foo = 'bar'; s['a'] = 'one'; delete s.gone; "
                        + "[s.foo, s.foo === 'bar', s.missing, 'a' in s, 'gone' in s, Object.keys(s).join(), "
                        + "typeof s.getItem].map(String).join('|')"));
        assertEquals(Map.of("a", "one", "b", "2", "foo", "bar"), state);
    }

    @Test
    public void forInListsTheVariables() {
        assertEquals("a,b", output(state("b", "2", "a", "1"), "var names = []; for (var k in localStorage) { names.push(k); } names.join()"));
    }

    @Test
    public void methodsMissingArgumentsThrowTypeErrorAsInBrowsers() {
        Set<String> calls = Set.of("getItem()", "setItem('a')", "removeItem()", "key()");
        for (String call : calls) {
            assertEquals(call, "TypeError", output(state(),
                    "try { localStorage." + call + "; 'no error' } catch (e) { e.name }"));
        }
    }

    @Test
    public void theApiCannotBeOverwrittenThroughProperties() {
        Map<String, Object> state = state();
        assertEquals("function|0", output(state,
                "localStorage.getItem = 'oops'; localStorage.length = 9; [typeof localStorage.getItem, localStorage.length].join('|')"));
        assertEquals(Map.of(), state);
    }
}
