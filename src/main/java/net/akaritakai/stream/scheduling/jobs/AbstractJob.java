package net.akaritakai.stream.scheduling.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.scheduling.EpochTime;
import net.akaritakai.stream.scheduling.JobParameters;
import net.akaritakai.stream.scheduling.JobParametersException;
import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import javax.management.ObjectName;

import static net.akaritakai.stream.config.GlobalNames.stateStoreName;

public abstract class AbstractJob implements Job {
    protected static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public AbstractJob() {
        TouchTimer.current().ifPresent(touchTimer -> touchTimer.touch("Construction {}", getClass()));
    }

    protected String writeValueAsString(Object object) throws JobExecutionException {
        try {
            return OBJECT_MAPPER.writeValueAsString(object);
        } catch (JsonProcessingException e) {
            throw new JobExecutionException(e);
        }
    }

    protected <T> T readValue(String source, Class<T> clazz) throws JobExecutionException {
        try {
            return OBJECT_MAPPER.readValue(source, clazz);
        } catch (JsonProcessingException e) {
            throw new JobExecutionException(e);
        }
    }

    @Override
    public final void execute(JobExecutionContext context) throws JobExecutionException {
        try {
            TouchTimer.current().ifPresent(touchTimer -> touchTimer.touch("execute {}", context.getFireInstanceId()));
            expandParameters(context);
            execute0(context);
            TouchTimer.current().ifPresent(touchTimer -> touchTimer.touch("done {}", context.getFireInstanceId()));
        } catch (JobExecutionException e) {
            TouchTimer.current().ifPresent(touchTimer -> touchTimer.touch("exeception {}", e));
            throw e;
        } catch (Exception e) {
            TouchTimer.current().ifPresent(touchTimer -> touchTimer.touch("exeception {}", e));
            throw new JobExecutionException(e);
        }
    }

    /**
     * Expands ${...} references in this run's merged job data (see {@link JobParameters}). Quartz builds
     * that map afresh for each run, so the stored job and trigger keep their references.
     */
    private static void expandParameters(JobExecutionContext context) throws JobExecutionException {
        try {
            JobParameters.expand(context.getMergedJobDataMap().getWrappedMap(), () -> {
                ObjectName name = Utils.get(context.getScheduler(), StateStoreMBean.KEY);
                return Utils.beanProxy(name != null ? name : stateStoreName, StateStoreMBean.class);
            }, EpochTime.of(context));
        } catch (IllegalArgumentException e) {
            throw new JobParametersException(e);
        }
    }

    protected abstract void execute0(JobExecutionContext context) throws Exception;
}