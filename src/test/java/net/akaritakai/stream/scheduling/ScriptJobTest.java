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
}
