package net.akaritakai.stream.scheduling.jobs;

import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

public class DoesNothing implements Job {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Does nothing; its result names the worker thread that ran it."
            + " Useful for testing triggers. No job parameters.";

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        context.setResult(Thread.currentThread());
    }
}
