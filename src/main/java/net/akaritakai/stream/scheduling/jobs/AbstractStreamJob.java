package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.scheduling.JobParameters;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.quartz.JobExecutionContext;

import javax.management.ObjectName;

public abstract class AbstractStreamJob extends AbstractJob {
    @Override
    protected void execute0(JobExecutionContext context) throws Exception {
        ObjectName objectName = Utils.get(context.getScheduler(), StreamerMBean.KEY);
        StreamerMBean streamer = Utils.beanProxy(objectName, StreamerMBean.class);
        execute1(context, streamer);
    }

    /** The milliseconds in the named parameter's value, a duration such as PT1M30S or milliseconds. */
    protected static long parseDuration(String name, String value) {
        try {
            return JobParameters.durationMillis(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " " + e.getMessage(), e);
        }
    }

    protected abstract void execute1(JobExecutionContext context, StreamerMBean streamer) throws Exception;
}
