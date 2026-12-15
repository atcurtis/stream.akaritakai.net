package net.akaritakai.stream.scheduling;

import org.quartz.JobExecutionException;

/**
 * A job didn't run because its parameters' {@code ${...}} references couldn't be expanded (see
 * {@link JobParameters}). {@link SchedulerRetryListener} doesn't retry it.
 */
public class JobParametersException extends JobExecutionException {
    public JobParametersException(IllegalArgumentException cause) {
        super(cause.getMessage(), cause, false);
    }
}
