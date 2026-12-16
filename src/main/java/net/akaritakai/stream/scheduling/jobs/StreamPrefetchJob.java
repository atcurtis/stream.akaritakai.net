package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.json.NumberToDurationConverter;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.quartz.JobExecutionContext;

import java.util.Optional;

public class StreamPrefetchJob extends AbstractStreamJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Fetches the opening segments of a media item to seed the proxy cache"
            + " before it plays; schedule it about 30 seconds before the StreamPlay trigger. Works whatever is playing."
            + " Parameters: streamName (required), the media name; seekTime, how far into the media playback"
            + " will start, a duration such as PT1M30S or milliseconds.";

    @Override
    protected void execute1(JobExecutionContext context, StreamerMBean streamer) throws Exception {
        StreamPrefetchRequest.StreamPrefetchRequestBuilder builder = StreamPrefetchRequest.builder()
                .name(context.getMergedJobDataMap().getString("streamName"));
        Optional.ofNullable(context.getMergedJobDataMap().get("seekTime")).map(String::valueOf)
                .map(t -> parseDuration("seekTime", t))
                .map(NumberToDurationConverter.INSTANCE::convert)
                .ifPresent(builder::seekTime);
        streamer.prefetchStream(builder.build());
    }
}
