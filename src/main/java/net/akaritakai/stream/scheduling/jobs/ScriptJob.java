package net.akaritakai.stream.scheduling.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import net.akaritakai.stream.models.telemetry.ExceptionEvent;
import net.akaritakai.stream.models.telemetry.StackTraceEntry;
import net.akaritakai.stream.scheduling.JobInterruptedException;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.script.ScriptManagerMBean;
import net.akaritakai.stream.script.StoppableRun;
import org.quartz.InterruptableJob;
import org.quartz.JobExecutionContext;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;

import java.util.NoSuchElementException;

import static net.akaritakai.stream.config.GlobalNames.scriptManagerName;

public class ScriptJob extends AbstractJob implements InterruptableJob {
    public static final String SCRIPT_NAME = "scriptName";
    public static final String SCRIPT_GROUP = "scriptGroup";

    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Runs a saved script, passing it all the job data."
            + " Parameters: scriptName, the script to run; scriptGroup, its group (default DEFAULT)."
            + " Without scriptName it runs the script with the job's own name and group."
            + " Interrupting the job stops the script.";

    private static ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final StoppableRun run = new StoppableRun();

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
        throw new JobExecutionException("Script " + script + " failed" + (message == null ? "" : ": " + message),
                ScriptError.of(result.getException()));
    }

    /**
     * The script's error, rebuilt from the record the script manager returns: the original exception
     * stays inside the script manager, so this carries its message, causes and stack frames instead.
     */
    public static final class ScriptError extends Exception {
        private ScriptError(String message, Throwable cause) {
            super(message, cause);
        }

        static ScriptError of(ExceptionEvent event) {
            if (event == null) {
                return null;
            }
            ScriptError error = new ScriptError(event.getMessage(), of(event.getCause()));
            StackTraceEntry[] entries = event.getStackTrace();
            StackTraceElement[] frames = new StackTraceElement[entries == null ? 0 : entries.length];
            for (int i = 0; i < frames.length; i++) {
                StackTraceEntry entry = entries[i];
                // The record keeps no class names; a frame without a method is the script itself.
                frames[i] = new StackTraceElement("", entry.getMethodName() == null ? "<script>" : entry.getMethodName(),
                        entry.getFileName(), entry.getLineNumber());
            }
            error.setStackTrace(frames);
            return error;
        }
    }

    @Override
    public void interrupt() {
        run.stop();
    }

    @Override
    protected void execute0(JobExecutionContext context) throws Exception {
        ScriptManagerMBean scriptManager = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
        JobKey script = scriptKey(context.getJobDetail().getKey(), context.getMergedJobDataMap());
        TaskEntry task = loadScript(scriptManager, script);

        TaskResult result = run.run(() -> scriptManager.executeTask(task, context.getMergedJobDataMap()));
        if (run.isStopped() && !result.isSuccess()) {
            throw new JobInterruptedException("Script " + script + " was interrupted");
        }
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
