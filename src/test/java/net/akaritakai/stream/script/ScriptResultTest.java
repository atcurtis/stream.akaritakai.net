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
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/** How a script's last value becomes the run's output. */
@Category(UnitTests.class)
public class ScriptResultTest {
    private static final String EPOCH = "1970-01-01T00:00:00.000Z";

    /** A successful run's output and the WARN and ERROR messages its logger received. */
    private record Run(String output, List<String> problems) {
    }

    private static Run run(Map<String, Object> state, String code) {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), state);
        String name = "result-" + UUID.randomUUID();
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TaskResult result = manager.executeTask(
                    TaskEntry.builder().name(name).group("test").code(code).build(), Map.of());
            assertTrue("script failed: " + result.getException(), result.isSuccess());
            return new Run(result.getOutput(), appender.list.stream()
                    .filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(Collectors.toList()));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static Run run(String code) {
        return run(new HashMap<>(), code);
    }

    /** The output, checking nothing was logged as a problem on the way. */
    private static String output(String code) {
        Run run = run(code);
        assertEquals(List.of(), run.problems());
        return run.output();
    }

    @Test
    public void aDateResultIsItsJson() {
        assertEquals('"' + EPOCH + '"', output("var then = new Date(0); then"));
    }

    @Test
    public void aDateInsideAnObjectIsItsJson() {
        assertEquals("{\"when\":\"" + EPOCH + "\",\"n\":1}", output("({when: new Date(0), n: 1})"));
    }

    @Test
    public void aDateInsideAnArrayIsItsJson() {
        assertEquals("[\"" + EPOCH + "\"]", output("[new Date(0)]"));
    }

    @Test
    public void nestedObjectsAndArraysAreJson() {
        assertEquals("{\"a\":[1,\"two\",{\"b\":true}],\"c\":null}", output("({a: [1, 'two', {b: true}], c: null})"));
    }

    @Test
    public void anObjectThatCannotBeJsonFallsBackToItsText() {
        assertEquals("[object Object]", output("var o = {}; o.self = o; o"));
    }

    @Test
    public void aFunctionResultIsItsText() {
        assertTrue(output("(function named() { return 1; })").contains("named"));
    }

    @Test
    public void stringsAndNumbersAreUnchanged() {
        assertEquals("abc", output("'abc'"));
        assertEquals("2", output("1 + 1"));
        assertEquals("1.5", output("3 / 2"));
    }

    @Test
    public void javaObjectsStillUseJackson() {
        assertEquals("[1,2]", output("java.util.List.of(1, 2)"));
    }

    @Test
    public void localStorageStoresDatesAsIso() {
        Map<String, Object> state = new HashMap<>();
        assertEquals(EPOCH, run(state, "localStorage.setItem('d', new Date(0)); localStorage.getItem('d')").output());
        assertEquals(EPOCH, state.get("d"));
        assertEquals("0", run(state, "String(new Date(localStorage.getItem('d')).getTime())").output());
    }

    @Test
    public void localStoragePropertyAssignmentStoresDatesAsIso() {
        Map<String, Object> state = new HashMap<>();
        run(state, "localStorage.d = new Date(0); 1");
        assertEquals(EPOCH, state.get("d"));
    }

    /** A run that is expected to fail: its result. */
    private static TaskResult failedRun(String code) {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());
        TaskResult result = manager.executeTask(
                TaskEntry.builder().name("result-" + UUID.randomUUID()).group("test").code(code).build(), Map.of());
        assertFalse("script succeeded with output " + result.getOutput(), result.isSuccess());
        return result;
    }

    @Test
    public void aResolvedPromiseResultIsItsValue() {
        assertEquals("42", output("Promise.resolve(42)"));
    }

    @Test
    public void aChainedPromiseResultIsItsFinalValue() {
        assertEquals("xy", output("new Promise(function (r) { r('x'); }).then(function (v) { return v + 'y'; })"));
    }

    @Test
    public void aPromiseOfAPromiseResultIsTheInnerValue() {
        assertEquals("{\"n\":7}", output("Promise.resolve(Promise.resolve({n: 7}))"));
    }

    @Test
    public void aRejectedPromiseFailsTheRunWithItsError() {
        TaskResult result = failedRun("Promise.reject(new Error('nope'))");
        assertTrue(String.valueOf(result.getException()), String.valueOf(result.getException()).contains("nope"));
    }

    @Test
    public void aPromiseThatNeverSettlesFailsTheRun() {
        TaskResult result = failedRun("new Promise(function () {})");
        assertTrue(String.valueOf(result.getException()),
                String.valueOf(result.getException()).contains("still pending"));
    }

    @Test
    public void aLargeNumberResultIsUnchanged() {
        assertEquals("1000000", output("1000000"));
    }
}
