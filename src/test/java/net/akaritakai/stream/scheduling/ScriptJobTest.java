package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.jobs.ScriptJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobDataMap;
import org.quartz.JobKey;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.NoSuchElementException;

import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.script.ScriptManagerMBean;
import org.quartz.JobExecutionException;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptJobTest {
    @Test
    public void runsTheScriptNamedByItsJobKeyByDefault() {
        assertEquals(JobKey.jobKey("lineup", "shows"),
                ScriptJob.scriptKey(JobKey.jobKey("lineup", "shows"), new JobDataMap()));
    }

    @Test
    public void scriptNameAndGroupParametersChooseTheScript() {
        JobDataMap data = new JobDataMap(Map.of("scriptName", "lineup", "scriptGroup", "shows"));
        assertEquals(JobKey.jobKey("lineup", "shows"), ScriptJob.scriptKey(JobKey.jobKey("Script"), data));
    }

    @Test
    public void scriptGroupDefaultsToDefault() {
        JobDataMap data = new JobDataMap(Map.of("scriptName", "lineup"));
        assertEquals(JobKey.jobKey("lineup", "DEFAULT"), ScriptJob.scriptKey(JobKey.jobKey("Script", "other"), data));
    }

    @Test
    public void aMissingScriptFailsWithItsName() {
        ScriptManagerMBean noScripts = (ScriptManagerMBean) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ScriptManagerMBean.class}, (proxy, method, args) -> {
                    throw new NoSuchElementException(); // what ScriptManager.loadTask throws
                });
        JobExecutionException e = assertThrows(JobExecutionException.class,
                () -> ScriptJob.loadScript(noScripts, JobKey.jobKey("lineup", "shows")));
        assertEquals("No saved script shows.lineup", e.getMessage());
    }

    @Test
    public void aScriptThatThrowsFailsTheJobWithItsMessage() throws Exception {
        TaskResult failed = TaskResult.builder().name("lineup").group("shows").success(false)
                .exception(net.akaritakai.stream.json.ExceptionConverter.INSTANCE.convert(
                        new RuntimeException("wrapper", new IllegalStateException("greeting is not defined"))))
                .build();
        JobExecutionException e = assertThrows(JobExecutionException.class,
                () -> ScriptJob.checkResult(failed, JobKey.jobKey("lineup", "shows")));
        assertEquals("Script shows.lineup failed: wrapper", e.getMessage());
    }

    @Test
    public void aScriptFailureWithoutAMessageStillFailsTheJob() {
        TaskResult failed = TaskResult.builder().name("lineup").group("shows").success(false).build();
        JobExecutionException e = assertThrows(JobExecutionException.class,
                () -> ScriptJob.checkResult(failed, JobKey.jobKey("lineup", "shows")));
        assertEquals("Script shows.lineup failed", e.getMessage());
    }

    @Test
    public void aScriptThatSucceedsPasses() throws Exception {
        ScriptJob.checkResult(TaskResult.builder().success(true).build(), JobKey.jobKey("lineup", "shows"));
    }

    @Test
    public void aScriptFailureCarriesTheScriptErrorAsItsCause() {
        TaskResult failed = TaskResult.builder().name("lineup").group("shows").success(false)
                .exception(net.akaritakai.stream.models.telemetry.ExceptionEvent.builder()
                        .message("ReferenceError: greeting is not defined")
                        .stackTrace(new net.akaritakai.stream.models.telemetry.StackTraceEntry[]{
                                net.akaritakai.stream.models.telemetry.StackTraceEntry.builder()
                                        .fileName("lineup.js").lineNumber(3).columnNumber(7).build()})
                        .cause(net.akaritakai.stream.models.telemetry.ExceptionEvent.builder()
                                .message("root cause").build())
                        .build())
                .build();
        JobExecutionException e = assertThrows(JobExecutionException.class,
                () -> ScriptJob.checkResult(failed, JobKey.jobKey("lineup", "shows")));

        Throwable cause = e.getCause();
        assertNotNull("the script's error should be the cause", cause);
        assertEquals("ReferenceError: greeting is not defined", cause.getMessage());
        assertEquals("lineup.js", cause.getStackTrace()[0].getFileName());
        assertEquals(3, cause.getStackTrace()[0].getLineNumber());
        assertEquals("root cause", cause.getCause().getMessage());
        assertEquals("Script shows.lineup failed: ReferenceError: greeting is not defined", e.getMessage());
    }
}
