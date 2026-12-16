package net.akaritakai.stream.script;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.scheduling.StateStore;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobDataMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

/** Scripts may use the objects they are given, but no other Java classes. */
@Category(UnitTests.class)
public class ScriptSandboxTest {
    private static final ScriptManager MANAGER = new ScriptManager(new HashMap<>());

    private static TaskResult run(String code) {
        return run(code, Map.of("greeting", "hello"));
    }

    private static TaskResult run(String code, Map<String, Object> job) {
        return MANAGER.executeTask(TaskEntry.builder().name("sandbox-" + UUID.randomUUID()).group("test")
                .code(code).build(), job);
    }

    private static String output(String code) {
        TaskResult result = run(code);
        assertTrue("script failed: " + result.getException(), result.isSuccess());
        return result.getOutput();
    }

    /** The script must fail, with a message saying Java is off limits. */
    private static void blocked(String code) {
        TaskResult result = run(code);
        assertFalse("should have been blocked, but returned " + result.getOutput(), result.isSuccess());
        String message = result.getException().getMessage();
        assertTrue("unclear error: " + message, message.contains("not available to scripts"));
    }

    /** The script must fail; how depends on Rhino, as long as it never reaches the class. */
    private static void fails(String code) {
        TaskResult result = run(code);
        assertFalse("should have failed, but returned " + result.getOutput(), result.isSuccess());
    }

    @Test
    public void javaPackagesAreNotAvailable() {
        blocked("new java.io.File('/etc/passwd').exists()");
        blocked("java.nio.file.Files.readString(java.nio.file.Path.of('config.json'))");
        blocked("java.net.http.HttpClient.newHttpClient()");
        blocked("java.lang.Runtime.getRuntime()");
        blocked("Packages.java.lang.System.getenv()");
        blocked("javax.script");
        blocked("new JavaImporter(java.io)");
        blocked("new JavaAdapter(java.lang.Runnable, {run: function () {}})");
    }

    @Test
    public void typeofJavaPackagesDoesNotThrow() {
        assertEquals("undefined", output("typeof java + typeof Packages === 'undefinedundefined' ? 'undefined' : typeof java"));
    }

    @Test
    public void givenObjectsCannotBeUsedToReachOtherClasses() {
        fails("log.getClass().getClassLoader().loadClass('java.lang.Runtime')");
        fails("localStorage.getClass().forName('java.lang.Runtime')");
        fails("job.getClass().getClassLoader()");
        fails("ChatSendRequest.getClassLoader()");
        fails("ChatSendRequest['class'].getClassLoader()");
        fails("var c = log['class']; c.forName('java.lang.Runtime')");
        fails("'text'.getClass ? 'text'.getClass().forName('java.lang.Runtime') : x.y");
    }

    @Test
    public void blockedClassesAreNamedInTheError() {
        TaskResult result = run("log.getClass()");
        assertFalse(result.isSuccess());
        assertTrue(result.getException().getMessage(), result.getException().getMessage()
                .startsWith("Java class \"java.lang.Class\" is not available to scripts"));
    }

    @Test
    public void givenObjectsStillWork() {
        assertEquals("hello", output("String(job.get('greeting'))"));
        assertEquals("stored", output("localStorage.setItem('sandbox', 'stored'); localStorage.getItem('sandbox')"));
        assertEquals("function function", output("typeof state.get + ' ' + typeof chat.isEnabled"));
        assertEquals("hi", output("String(ChatSendRequest.builder().message('hi').build().getMessage())"));
        assertEquals("TEXT", output("String(ChatMessageType.TEXT)"));
        assertEquals("logged", output("log.info('from the sandbox'); console.log('ok'); 'logged'"));
    }

    @Test
    public void aJobsParametersCanBeReadInEveryWay() {
        // As a scheduled script gets them, unlike the maps of other tests.
        JobDataMap job = new JobDataMap(Map.of("show", "Kuma"));
        for (String code : List.of("interpolate('${show}', job)", "String(job.values().iterator().next())",
                "String(job.get(job.keySet().iterator().next()))", "String(job.getString('show'))")) {
            TaskResult result = run(code, job);
            assertTrue(code + " failed: " + result.getException(), result.isSuccess());
            assertEquals(code, "Kuma", result.getOutput());
        }
    }

    @Test
    public void theStateStoresEntriesCanBeRead() {
        assertTrue(ScriptSandbox.visibleToScripts(new StateStore().entrySet().getClass().getName()));
        assertFalse(ScriptSandbox.visibleToScripts(StateStore.class.getName()));
    }

    @Test
    public void arraysAreVisibleWhenTheirElementsAre() {
        assertTrue(ScriptSandbox.visibleToScripts(String[][].class.getName()));
        assertTrue(ScriptSandbox.visibleToScripts(byte[].class.getName()));
        assertFalse(ScriptSandbox.visibleToScripts(Class[].class.getName()));
        assertFalse(ScriptSandbox.visibleToScripts(java.io.File[][].class.getName()));
    }

    @Test
    public void aCaughtJavaExceptionLeadsNowhere() {
        assertEquals("undefined undefined", output("var r; try { ChatMessageType.valueOf('NONE') } catch (e) {"
                + " r = typeof e.javaException + ' ' + typeof e.rhinoException } r"));
    }

    @Test
    public void aChatMessageNeedsNoSourceAddress() {
        // Scripts can't name the address the server's own messages use.
        blocked("net.akaritakai.stream.handler.Util.ANY");
        assertEquals("null", output("String(ChatSendRequest.builder().message('hi').build().getSource())"));
    }

    @Test
    public void sleepPausesTheScript() {
        assertEquals("true", output("var t = Date.now(); sleep(50); String(Date.now() - t >= 49)"));
    }

    @Test
    public void aScriptCannotReplaceTheHelpersTheServerUses() {
        assertEquals("5", output("function awaitSync() { return 'mine' } Promise.resolve(5)"));
    }

    @Test
    public void plainJavaScriptIsUnaffected() {
        assertEquals("[1,2,3] 42 2026", output("JSON.stringify([1, 2, 3]) + ' ' + (40 + 2) + ' ' + new Date(Date.UTC(2026, 0, 1)).getUTCFullYear()"));
        assertEquals("3", output("var p = Promise.resolve(3); var seen; p.then(function (v) { seen = v; }); 3"));
    }
}
