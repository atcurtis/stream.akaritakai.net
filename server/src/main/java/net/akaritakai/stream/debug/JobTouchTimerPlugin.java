package net.akaritakai.stream.debug;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.impl.matchers.EverythingMatcher;
import org.quartz.listeners.JobListenerSupport;
import org.quartz.spi.ClassLoadHelper;
import org.quartz.spi.SchedulerPlugin;

public class JobTouchTimerPlugin extends JobListenerSupport implements SchedulerPlugin {

    private static final Logger LOG = LogManager.getLogger(JobTouchTimerPlugin.class);

    private String name;
    @Override
    public String getName() {
        return name;
    }

    @Override
    public void initialize(String name, Scheduler scheduler, ClassLoadHelper loadHelper) throws SchedulerException {
        this.name = name;
        scheduler.getListenerManager().addJobListener(this, EverythingMatcher.allJobs());
    }

    @Override
    public void start() {

    }

    @Override
    public void shutdown() {

    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
        TouchTimer touchTimer = new TouchTimer();
        TouchTimer.LOCAL.set(touchTimer);
        touchTimer.touch("jobToBeExecuted: {}", context.getFireInstanceId());
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
        TouchTimer touchTimer = TouchTimer.LOCAL.get();
        TouchTimer.LOCAL.remove();
        if (jobException != null) {
            LOG.error("Job execution failed, {}", touchTimer, jobException);
        } else {
            LOG.info("Job completed, {}", touchTimer);
        }
    }
}
