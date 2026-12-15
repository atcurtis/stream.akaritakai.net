package net.akaritakai.stream.script;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.script.ScriptEngineManager;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** A script's own top-level variables, and the ones it is given. */
@Category(UnitTests.class)
public class ScriptScopeTest {
    private static TaskResult run(String code) {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());
        return manager.executeTask(TaskEntry.builder().name("scope-" + UUID.randomUUID()).group("test").code(code)
                .build(), Map.of("show", "Kuma"));
    }

    private static void assertOutput(String expected, String code) {
        TaskResult result = run(code);
        assertTrue(code + " failed: " + result.getException(), result.isSuccess());
        assertEquals(code, expected, result.getOutput());
    }

    private static String error(String code) {
        TaskResult result = run(code);
        assertFalse(code + " should fail", result.isSuccess());
        return result.getException().getMessage();
    }

    @Test
    public void constWorksAtTheTopLevel() {
        assertOutput("1", "const X = 1; X");
        assertOutput("3", "const {p, q} = {p: 1, q: 2}; p + q");
        assertOutput("7", "const [p] = [7]; p");
        assertOutput("5", "const f = () => 5; f()");
    }

    @Test
    public void constWorksInTopLevelBlocks() {
        assertOutput("1", "{ const X = 1; X }");
        assertOutput("2", "if (true) { const X = 2; X }");
        assertOutput("3", "try { const X = 3; X } catch (e) { 'caught ' + e }");
    }

    @Test
    public void functionsSeeTopLevelVariables() {
        assertOutput("6", "const A = 1; let b = 2; var c = 3; function sum() { return A + b + c } sum()");
    }

    @Test
    public void aConstKeepsItsValue() {
        assertOutput("1", "const X = 1; X = 2; X");
    }

    @Test
    public void givenVariablesCanBeReadAndReassignedButNotRedeclaredAsConst() {
        assertOutput("Kuma", "job.get('show')");
        assertOutput("2", "job = 2; job");
        assertOutput("3", "var job = 3; job");
        assertTrue(error("const job = 4").contains("redeclaration of var job"));
    }

    @Test
    public void helpersAndResultsStillWork() {
        assertOutput("Gorge", "const title = 'The Gorge'; stripArticles(title)");
        assertOutput("{\"a\":[1,2]}", "const A = {a: [1, 2]}; A");
        assertOutput("9", "const P = Promise.resolve(8); P.then(x => x + 1)");
        assertEquals("hi\n", run("const M = 'hi'; print(M)").getStdout());
    }

    @Test
    public void aScriptsVariablesDoNotReachTheNextOne() {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());
        TaskEntry.TaskEntryBuilder task = TaskEntry.builder().name("scope-twice").group("test");
        assertTrue(manager.executeTask(task.code("const X = 1; let y = 2; X").build(), Map.of()).isSuccess());

        assertEquals("undefined undefined",
                manager.executeTask(task.code("typeof X + ' ' + typeof y").build(), Map.of()).getOutput());
    }

    @Test
    public void errorsGiveTheEditorsLineNumber() {
        assertTrue(error("let a = 1;\nlet b = 2;\nthrow new Error('boom')").contains("eval#3"));
    }
}
