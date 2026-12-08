package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.streamer.StreamerMBean;
import org.quartz.JobExecutionContext;

public class StreamStopJob extends AbstractStreamJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Stops the stream. No job parameters.";

    @Override
    protected void execute1(JobExecutionContext context, StreamerMBean streamer) throws Exception {
        streamer.stopStream();
    }
}
