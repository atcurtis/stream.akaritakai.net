package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.json.NumberToDurationConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;
import net.akaritakai.stream.models.stream.StreamState;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import net.akaritakai.stream.scheduling.EpochTime;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.quartz.InterruptableJob;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.UnableToInterruptJobException;

import javax.management.*;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

public class StreamPlayJob extends AbstractStreamJob implements InterruptableJob, NotificationListener {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Plays a media item and runs until the stream moves off it, then stops the stream if it is"
            + " still on that item. Parameters: streamName (required), the media name; seekTime, how far"
            + " into the media to start from; delay, how long to wait before playing (both a duration such as"
            + " PT1M30S, or milliseconds); startAt, when to start: a time of day such as 17:00 or"
            + " 17:00:30, in the trigger's time zone (tomorrow if that minute, or second if given, was over when the trigger fired), a duration from now such as"
            + " PT5M, or epoch milliseconds (the delay is added to it). Interrupting the job stops waiting.";


    private CountDownLatch countDownLatch;

    @Override
    public void interrupt() throws UnableToInterruptJobException {
        countDownLatch.countDown();
    }

    static StreamStartRequest buildRequest(JobExecutionContext context) {
        JobDataMap data = context.getMergedJobDataMap();
        StreamStartRequest.StreamStartRequestBuilder builder = StreamStartRequest.builder()
                .name(Objects.requireNonNull(data.get("streamName"), "streamName is required").toString());
        Optional.ofNullable(data.get("seekTime")).map(String::valueOf).map(t -> parseDuration("seekTime", t))
                .map(NumberToDurationConverter.INSTANCE::convert)
                .ifPresent(builder::seekTime);
        Optional.ofNullable(data.get("delay")).map(String::valueOf).map(t -> parseDuration("delay", t))
                .map(NumberToDurationConverter.INSTANCE::convert)
                .ifPresent(builder::delay);
        Optional.ofNullable(data.get("startAt")).map(String::valueOf).map(t -> parseTime(context, t))
                .map(NumberToInstantConverter.INSTANCE::convert)
                .ifPresent(builder::startAt);
        return builder.build();
    }

    /** The epoch milliseconds that a startAt value means to this run. */
    static long parseTime(JobExecutionContext context, String value) {
        try {
            return EpochTime.of(context).parse(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("startAt " + e.getMessage(), e);
        }
    }

    @Override
    protected void execute1(JobExecutionContext context, StreamerMBean streamer) throws Exception {
        Handback handback = new Handback(buildRequest(context));

        streamer.addNotificationListener(this, null, handback);
        try {
            countDownLatch = handback.latch;
            streamer.startStream(handback.request);
            countDownLatch.await();

            // Once the stream has moved off the film, the same film playing is another showing of it
            if (!handback.movedOff && handback.request.getName().equals(streamer.getCurrentStreamName())) {
                streamer.stopStream();
            }
        } finally {
            try {
                streamer.removeNotificationListener(this, null, handback);
            } catch (ListenerNotFoundException e) {
                throw new JobExecutionException(e);
            }
        }
    }

    @Override
    public void handleNotification(Notification notification, Object handbackObject) {
        switch (notification.getMessage()) {
            case "StreamState":
                if (!(handbackObject instanceof Handback handback)) {
                    return;
                }
                StreamState state = (StreamState) ((AttributeChangeNotification) notification).getNewValue();
                if (handback.request.getName().equals(state.getStreamName())) {
                    return;
                }

                handback.movedOff = true;
                handback.latch.countDown();
                break;
        }
    }

    private static class Handback {
        final StreamStartRequest request;
        final CountDownLatch latch;
        volatile boolean movedOff;

        private Handback(StreamStartRequest request) {
            this.request = Objects.requireNonNull(request);
            this.latch = new CountDownLatch(1);
        }
    }
}
