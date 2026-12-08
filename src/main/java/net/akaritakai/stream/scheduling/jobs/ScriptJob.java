package net.akaritakai.stream.scheduling.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.models.telemetry.ExceptionEvent;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.script.ScriptManagerMBean;
import org.quartz.JobExecutionContext;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;

import java.util.NoSuchElementException;

import static net.akaritakai.stream.config.GlobalNames.scriptManagerName;

public class ScriptJob extends AbstractJob {
    public static final String SCRIPT_NAME = "scriptName";
    public static final String SCRIPT_GROUP = "scriptGroup";

    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Runs a saved script, passing it all the job data."
            + " Parameters: scriptName, the script to run; scriptGroup, its group (default DEFAULT)."
            + " Without scriptName it runs the script with the job's own name and group.";

    private static ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * The saved script to run: the one the scriptName and scriptGroup parameters name, else the one with
     * the job's own name and group.
     */
    public static JobKey scriptKey(JobKey jobKey, JobDataMap data) {
        String name = data.getString(SCRIPT_NAME);
        if (name == null || name.isBlank()) {
            return jobKey;
        }
        String group = data.getString(SCRIPT_GROUP);
        return JobKey.jobKey(name, group == null || group.isBlank() ? JobKey.DEFAULT_GROUP : group);
    }

    /** Loads the saved script, failing the job with the script's name when there is none. */
    public static TaskEntry loadScript(ScriptManagerMBean scriptManager, JobKey script) throws Exception {
        try {
            return scriptManager.loadTask(script.getName(), script.getGroup());
        } catch (NoSuchElementException e) {
            throw new JobExecutionException("No saved script " + script, e);
        }
    }

    /** Fails the job when the script threw, with the first message in the error's cause chain. */
    public static void checkResult(TaskResult result, JobKey script) throws JobExecutionException {
        if (result.isSuccess()) {
            return;
        }
        String message = null;
        for (ExceptionEvent e = result.getException(); e != null && message == null; e = e.getCause()) {
            if (e.getMessage() != null && !e.getMessage().isBlank()) {
                message = e.getMessage();
            }
        }
        throw new JobExecutionException("Script " + script + " failed" + (message == null ? "" : ": " + message));
    }

    @Override
    protected void execute0(JobExecutionContext context) throws Exception {
        ScriptManagerMBean scriptManager = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
        JobKey script = scriptKey(context.getJobDetail().getKey(), context.getMergedJobDataMap());
        TaskEntry task = loadScript(scriptManager, script);

        TaskResult result = scriptManager.executeTask(task, context.getMergedJobDataMap());
        checkResult(result, script);

        if (result.getOutputClassName() != null) {
            Class<?> cls = Class.forName(result.getOutputClassName());
            if (CharSequence.class.isAssignableFrom(cls) || Number.class.isAssignableFrom(cls)) {
                context.setResult(result.getOutput());
            } else {
                context.setResult(OBJECT_MAPPER.readValue(result.getOutput(), cls));
            }
        }
    }
}
