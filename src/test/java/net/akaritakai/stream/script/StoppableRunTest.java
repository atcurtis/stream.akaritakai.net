package net.akaritakai.stream.script;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import javax.script.ScriptEngineManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** What a script can still do once it has been stopped. */
@Category(UnitTests.class)
public class StoppableRunTest {
    private static final String WAIT = "waitUntilTimeOfDay('23:59:59', function () {}, 100000);";

    private final Map<String, Object> state = new ConcurrentHashMap<>();
    private final ScriptManager manager = new ScriptManager(
            new ScriptEngineManager().getEngineByMimeType("application/javascript"), state);
    private final StoppableRun run = new StoppableRun();

    private TaskResult execute(StoppableRun run, String code) {
        return run.run(() -> manager.executeTask(
                TaskEntry.builder().name("stoppable").group("test").code(code).build(), Map.of()));
    }

    /** Starts the script, stops it once its thread is in the given state, and waits for it to end. */
    private void stopOnceIn(Thread.State wanted, StoppableRun run, String code) throws Exception {
        Thread thread = new Thread(() -> execute(run, code));
        thread.setDaemon(true);
        thread.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (thread.getState() != wanted || (wanted == Thread.State.RUNNABLE && !state.containsKey("started"))) {
            assertTrue("never " + wanted, System.nanoTime() < deadline);
            Thread.sleep(5);
        }
        run.stop();
        thread.join(5000);
        assertFalse("still running 5 s after it was stopped", thread.isAlive());
    }

    /** Rhino counts instructions from before the stop too, so when it next checks depends on what ran before. */
    @Test
    public void aWaitingScriptRunsItsFinallyWhateverRanBefore() throws Exception {
        List<Integer> lost = new ArrayList<>();
        for (int n = 0; n < 300; n += 5) {
            state.clear();
            stopOnceIn(Thread.State.TIMED_WAITING, new StoppableRun(), "for (var i = 0; i < " + n + "; i++) {}"
                    + " try { " + WAIT + " } finally { localStorage.setItem('f', 'false'); }");
            if (!"false".equals(state.get("f"))) {
                lost.add(n);
            }
        }
        assertEquals("loop counts whose finally was cut short", List.of(), lost);
    }

    @Test
    public void aFinallyCanRunForMoreThanOneCheck() throws Exception {
        stopOnceIn(Thread.State.TIMED_WAITING, run, "try { " + WAIT + " } finally {"
                + " for (var i = 0; i < 5000; i++) {} localStorage.setItem('f', 'false'); }");

        assertEquals("false", state.get("f"));
    }

    @Test
    public void anEndlessFinallyIsStopped() throws Exception {
        stopOnceIn(Thread.State.TIMED_WAITING, run, "try { " + WAIT + " } finally { while (true) {} }");
    }

    @Test
    public void anEndlessLoopThatCatchesEveryErrorIsStopped() throws Exception {
        stopOnceIn(Thread.State.RUNNABLE, run, "localStorage.setItem('started', 'yes');"
                + " while (true) { try { while (true) {} } catch (e) {} }");
    }

    @Test
    public void aScriptStoppedBeforeItStartsGetsNoTimeToTidyUp() {
        run.stop();
        TaskResult result = execute(run, "for (var i = 0; i < 5000; i++) {} localStorage.setItem('ran', 'yes');");

        assertFalse(result.isSuccess());
        assertNull(state.get("ran"));
    }
}
