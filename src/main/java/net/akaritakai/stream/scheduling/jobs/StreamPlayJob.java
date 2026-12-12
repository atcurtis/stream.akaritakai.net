package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.json.NumberToDurationConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;
import net.akaritakai.stream.models.stream.StreamState;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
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
            + " still on that item. Parameters: streamName (required), the media name; seekTime, milliseconds"
            + " into the media to start from; delay, milliseconds to wait before playing; startAt, when to"
            + " start, in epoch milliseconds (the delay is added to it). Interrupting the job stops waiting.";


    private CountDownLatch countDownLatch;

    @Override
    public void interrupt() throws UnableToInterruptJobException {
        countDownLatch.countDown();
    }

    private StreamStartRequest buildRequest(JobExecutionContext context) {
        JobDataMap data = context.getMergedJobDataMap();
        StreamStartRequest.StreamStartRequestBuilder builder = StreamStartRequest.builder()
                .name(Objects.requireNonNull(data.get("streamName"), "streamName is required").toString());
        Optional.ofNullable(data.get("seekTime")).map(String::valueOf).map(Long::parseLong)
                .map(NumberToDurationConverter.INSTANCE::convert)
                .ifPresent(builder::seekTime);
        Optional.ofNullable(data.get("delay")).map(String::valueOf).map(Long::parseLong)
                .map(NumberToDurationConverter.INSTANCE::convert)
                .ifPresent(builder::delay);
        Optional.ofNullable(data.get("startAt")).map(String::valueOf).map(Long::parseLong)
                .map(NumberToInstantConverter.INSTANCE::convert)
                .ifPresent(builder::startAt);
        return builder.build();
    }

    @Override
    protected void execute1(JobExecutionContext context, StreamerMBean streamer) throws Exception {
        Handback handback = new Handback(buildRequest(context));

        streamer.addNotificationListener(this, null, handback);
        try {
            countDownLatch = handback.latch;
            streamer.startStream(handback.request);
            countDownLatch.await();

            StreamState state = readValue(streamer.getState(), StreamState.class);

            if (handback.request.getName().equals(state.getMediaName())) {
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
                if (handback.request.getName().equals(state.getMediaName())) {
                    return;
                }

                handback.latch.countDown();
                break;
        }
    }

    private static class Handback {
        final StreamStartRequest request;
        final CountDownLatch latch;

        private Handback(StreamStartRequest request) {
            this.request = Objects.requireNonNull(request);
            this.latch = new CountDownLatch(1);
        }
    }
}
