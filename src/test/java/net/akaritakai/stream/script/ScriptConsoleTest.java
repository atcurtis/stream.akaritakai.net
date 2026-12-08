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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptConsoleTest {
    private static final ScriptManager MANAGER = newManager();

    /** One script run, with everything its logger received. */
    private static final class Run {
        final TaskResult result;
        final List<ILoggingEvent> events;

        Run(TaskResult result, List<ILoggingEvent> events) {
            this.result = result;
            this.events = events;
        }

        /** "LEVEL message" for each line, without the [NNNN] sequence prefix. */
        List<String> lines() {
            return events.stream()
                    .map(e -> e.getLevel() + " " + e.getFormattedMessage().replaceFirst("^\\[\\d{4}] ", ""))
                    .collect(Collectors.toList());
        }
    }

    private static ScriptManager newManager() {
        return new ScriptManager(new ScriptEngineManager().getEngineByMimeType("application/javascript"));
    }

    /** Runs code as a script with its own name, so parallel tests never share a logger. */
    private static Run run(String code) {
        return run(MANAGER, code);
    }

    private static Run run(ScriptManager manager, String code) {
        String name = "console-" + UUID.randomUUID();
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TaskResult result = manager.executeTask(
                    TaskEntry.builder().name(name).group("test").code(code).build(), Map.of());
            return new Run(result, List.copyOf(appender.list));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static Run succeeds(String code) {
        return succeeds(MANAGER, code);
    }

    private static Run succeeds(ScriptManager manager, String code) {
        Run run = run(manager, code);
        assertTrue("script failed: " + run.result.getException(), run.result.isSuccess());
        return run;
    }

    @Test
    public void loggingMethodsGoToTheMatchingLevels() {
        Run run = succeeds("console.log('a'); console.info('b'); console.debug('c'); console.warn('d'); console.error('e');");
        assertEquals(List.of("INFO a", "INFO b", "DEBUG c", "WARN d", "ERROR e"), run.lines());
    }

    @Test
    public void linesShareTheSequenceNumbersWithPrintedOutput() {
        // Rhino's print goes to the engine's latest script, so this test needs an engine of its own.
        Run run = succeeds(newManager(), "print('printed'); console.log('logged'); print('printed again');");
        assertEquals(List.of("[0001] printed", "[0002] logged", "[0003] printed again"),
                run.events.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList()));
    }

    @Test
    public void argumentsAreJoinedWithSpacesAndFormatted() {
        Run run = succeeds("console.log('x', 1, 1.5, {a: [1, 2]}, [3], null, undefined, true);");
        assertEquals(List.of("INFO x 1 1.5 {\"a\":[1,2]} [3] null undefined true"), run.lines());
    }

    @Test
    public void formatSpecifiersAreSubstituted() {
        Run run = succeeds("console.log('%s has %d items, %i left, costing %f; %o %O %cdone 100%%', "
                + "'cart', 3.7, -2.5, 2.5, {a: 1}, [2], 'color: red', 'extra');");
        assertEquals(List.of("INFO cart has 3 items, -2 left, costing 2.5; {\"a\":1} [2] done 100% extra"), run.lines());
    }

    @Test
    public void specifiersWithoutArgumentsStayAsTheyAre() {
        Run run = succeeds("console.log('%s and %d', 'one');");
        assertEquals(List.of("INFO one and %d"), run.lines());
    }

    @Test
    public void javaObjectsAndErrorsPrintReadably() {
        Run run = succeeds("console.log(new java.lang.StringBuilder('from java')); "
                + "var o = {}; o.self = o; console.log(o); "
                + "console.log(new Error('boom'));");
        List<String> lines = run.lines();
        assertEquals("INFO from java", lines.get(0));
        assertEquals("INFO [object Object]", lines.get(1));
        assertTrue(lines.get(2), lines.get(2).startsWith("INFO Error: boom"));
    }

    @Test
    public void assertLogsAnErrorOnlyWhenTheConditionFails() {
        Run run = succeeds("console.assert(true, 'not logged'); console.assert(1 > 2, 'math is %s', 'hard'); console.assert(false);");
        assertEquals(List.of("ERROR Assertion failed: math is hard", "ERROR Assertion failed"), run.lines());
    }

    @Test
    public void traceLogsTheMessageAndTheScriptsStack() {
        Run run = succeeds("function inner() { console.trace('here', 1); }\ninner();");
        assertEquals(1, run.events.size());
        assertEquals(Level.TRACE, run.events.get(0).getLevel());
        String[] lines = run.events.get(0).getFormattedMessage().split("\n");
        assertTrue(lines[0], lines[0].endsWith("here 1"));
        assertTrue("expected stack lines: " + String.join("|", lines), lines.length > 1);
        assertTrue("the first frame should be the script's, not the console's: " + String.join("|", lines),
                lines[1].contains("(inner)"));
    }

    @Test
    public void countKeepsAPerLabelTally() {
        Run run = succeeds("console.count(); console.count(); console.count('x'); console.countReset(); "
                + "console.count(); console.countReset('nope');");
        assertEquals(List.of("INFO default: 1", "INFO default: 2", "INFO x: 1", "INFO default: 1",
                "WARN Count for 'nope' does not exist"), run.lines());
    }

    @Test
    public void timersReportElapsedTime() {
        Run run = succeeds("console.time('t'); console.time('t'); console.timeLog('t', 'so far'); "
                + "console.timeEnd('t'); console.timeEnd('t'); console.timeLog('gone');");
        List<String> lines = run.lines();
        assertEquals(5, lines.size());
        assertEquals("WARN Timer 't' already exists", lines.get(0));
        assertTrue(lines.get(1), lines.get(1).matches("INFO t: \\d+(\\.\\d+)? ms so far"));
        assertTrue(lines.get(2), lines.get(2).matches("INFO t: \\d+(\\.\\d+)? ms"));
        assertEquals("WARN Timer 't' does not exist", lines.get(3));
        assertEquals("WARN Timer 'gone' does not exist", lines.get(4));
    }

    @Test
    public void groupsIndentWhatIsLoggedInsideThem() {
        Run run = succeeds("console.group('outer'); console.log('a'); console.groupCollapsed(); "
                + "console.warn('b\\nc'); console.groupEnd(); console.groupEnd(); console.groupEnd(); console.log('d');");
        assertEquals(List.of("INFO outer", "INFO   a", "WARN     b\n    c", "INFO d"), run.lines());
    }

    @Test
    public void tableAndDirLogLikeLog() {
        Run run = succeeds("console.table([{a: 1}]); console.dir({b: 2}); console.dirxml('x');");
        assertEquals(List.of("INFO [{\"a\":1}]", "INFO {\"b\":2}", "INFO x"), run.lines());
    }

    @Test
    public void unsupportedMethodsDoNothing() {
        Run run = succeeds("console.clear(); console.profile('p'); console.profileEnd('p'); console.timeStamp('s');");
        assertEquals(List.of(), run.lines());
    }

    @Test
    public void oddArgumentsNeverThrow() {
        succeeds("console.log(); console.count(undefined); console.time(); console.timeEnd(); console.group(); "
                + "console.log({toJSON: function () { throw new Error('no'); }}); console.log('%d', {}); "
                + "console.trace(); console.assert();");
    }

    @Test
    public void runsDoNotShareCountersOrTimers() {
        String code = "console.count('shared'); console.time('shared');";
        assertEquals("INFO shared: 1", succeeds(code).lines().get(0));
        Run second = succeeds(code);
        assertEquals(List.of("INFO shared: 1"), second.lines());
    }

    @Test
    public void scriptsThatDoNotUseConsoleBehaveAsBefore() {
        Run run = succeeds("var x = 20; x + 22");
        assertEquals("42", run.result.getOutput());
        assertEquals(List.of(), run.lines());
    }
}
