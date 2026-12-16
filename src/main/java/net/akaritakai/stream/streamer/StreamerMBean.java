package net.akaritakai.stream.streamer;

import net.akaritakai.stream.models.stream.request.StreamResumeRequest;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import net.akaritakai.stream.scheduling.SchedulerAttribute;

import javax.annotation.Nonnull;
import javax.management.NotificationEmitter;
import javax.management.ObjectName;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

public interface StreamerMBean extends NotificationEmitter {
    SchedulerAttribute<ObjectName> KEY = SchedulerAttribute.instanceOf(StreamerMBean.class.getName(), ObjectName.class);

    default StreamResumeRequest.StreamResumeRequestBuilder streamResumeRequestBuilder() {
        return StreamResumeRequest.builder();
    }

    default StreamStartRequest.StreamStartRequestBuilder streamStartRequestBuilder() {
        return StreamStartRequest.builder();
    }

    default StreamPrefetchRequest.StreamPrefetchRequestBuilder streamPrefetchRequestBuilder() {
        return StreamPrefetchRequest.builder();
    }

    String getState();
    void stopStream();
    void resumeStream(@Nonnull StreamResumeRequest streamResumeRequest);
    void pauseStream();
    void startStream(@Nonnull StreamStartRequest streamStartRequest);

    /**
     * Fetches the opening segments of a stream, from its seek time, to seed the proxy cache before it starts.
     * Works whatever is playing. Returns once the playlists are loaded; the segments are fetched in the background.
     */
    void prefetchStream(@Nonnull StreamPrefetchRequest streamPrefetchRequest);
    List<String> listStreams(String filter);
    String getStatus();
    boolean isLive();
    String getCurrentPlaylist();
    /** The title viewers see. */
    String getCurrentMediaName();
    /** The name the stream was started with. */
    String getCurrentStreamName();
    Duration getCurrentDuration();
    Instant getCurrentStartTime();
    Instant getCurrentEndTime();

}
