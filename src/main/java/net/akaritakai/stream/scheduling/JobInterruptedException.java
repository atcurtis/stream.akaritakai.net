package net.akaritakai.stream.scheduling;

import org.quartz.JobExecutionException;

/** A job ended early because someone interrupted it. {@link SchedulerRetryListener} doesn't retry it. */
public class JobInterruptedException extends JobExecutionException {
    public JobInterruptedException(String message) {
        super(message);
    }
}
