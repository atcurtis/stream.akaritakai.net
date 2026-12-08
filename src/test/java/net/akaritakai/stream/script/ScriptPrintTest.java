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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptPrintTest {
    private static ScriptManager newManager() {
        return new ScriptManager(new ScriptEngineManager().getEngineByMimeType("application/javascript"));
    }

    /** A run's result and the messages its logger received, without their [NNNN] prefixes. */
    private record Run(TaskResult result, List<String> logged) {
    }

    private static Run run(ScriptManager manager, String name, String code) {
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TaskResult result = manager.executeTask(
                    TaskEntry.builder().name(name).group("test").code(code).build(), Map.of());
            assertTrue("script failed: " + result.getException(), result.isSuccess());
            return new Run(result, appender.list.stream()
                    .map(e -> e.getFormattedMessage().replaceFirst("^\\[\\d{4}] ", ""))
                    .collect(Collectors.toList()));
        } finally {
            logger.detachAppender(appender);
        }
    }

    /** Rhino's print writes its arguments with no separator between them, then a newline. */
    @Test
    public void printKeepsRhinosOutputFormat() {
        Run run = run(newManager(), "print-" + UUID.randomUUID(), "print('a', 1, 1.5, {}, null, undefined, true); print();");
        assertEquals(List.of("a11.5[object Object]nullundefinedtrue", ""), run.logged());
        assertEquals("a11.5[object Object]nullundefinedtrue\n\n", run.result().getStdout());
    }

    @Test
    public void concurrentRunsOnOneManagerKeepTheirOwnPrintedOutput() throws Exception {
        ScriptManager manager = newManager();
        int scripts = 4;
        int lines = 40;
        CyclicBarrier start = new CyclicBarrier(scripts);
        ExecutorService pool = Executors.newFixedThreadPool(scripts);
        try {
            List<Future<Run>> runs = new ArrayList<>();
            for (int s = 0; s < scripts; s++) {
                String token = "script" + s;
                runs.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return run(manager, token + "-" + UUID.randomUUID(),
                            "for (var i = 0; i < " + lines + "; i++) { print('" + token + " line ' + i); "
                                    + "java.lang.Thread.sleep(1); }");
                }));
            }
            for (int s = 0; s < scripts; s++) {
                Run run = runs.get(s).get(60, TimeUnit.SECONDS);
                List<String> expected = new ArrayList<>();
                for (int i = 0; i < lines; i++) {
                    expected.add("script" + s + " line " + i);
                }
                assertEquals("script" + s + "'s log", expected, run.logged());
                assertEquals("script" + s + "'s stdout",
                        expected.stream().map(line -> line + "\n").collect(Collectors.joining()),
                        run.result().getStdout());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void runsDoNotShareChangesToStandardObjects() {
        ScriptManager manager = newManager();
        run(manager, "leak-" + UUID.randomUUID(), "Array.prototype.leaked = 'yes'; Math.leaked = 'yes'; JSON.stringify = null;");
        Run second = run(manager, "leak-" + UUID.randomUUID(),
                "[typeof [].leaked, typeof Math.leaked, typeof JSON.stringify].join(' ')");
        assertEquals("undefined undefined function", second.result().getOutput());
    }
}
