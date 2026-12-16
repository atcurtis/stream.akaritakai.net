package net.akaritakai.stream.telemetry;

import net.akaritakai.stream.models.telemetry.TelemetryEvent;
import net.akaritakai.stream.models.telemetry.TelemetryEventRequest;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

public final class TelemetryStatistics {

    private static final int MAX_PACKETS = 10;
    private static final double MAX_SOURCE_JITTER_SEC = 0.02;
    // Browsers report every second. Once one misses a few, we can't tell whether it is still playing.
    private static final Duration MAX_EXTRAPOLATION = Duration.ofSeconds(3);

    public final UUID uuid;
    private InetAddress ipAddress;
    private final LinkedList<TelemetryPacket> events;

    public TelemetryStatistics(UUID id) {
        uuid = Objects.requireNonNull(id);
        events = new LinkedList<>();
    }

    public synchronized InetAddress getIpAddress() {
        return ipAddress;
    }

    public void storeEvent(TelemetryEvent event) {
        storeEvent(event, Instant.now());
    }

    synchronized void storeEvent(TelemetryEvent event, Instant received) {
        assert uuid.equals(event.getRequest().getId());

        if (event.getIpAddress() != null) {
            ipAddress = event.getIpAddress();
        }

        events.addLast(new TelemetryPacket(event.getRequest(), received));
        while (events.size() > MAX_PACKETS) {
            events.removeFirst();
        }
    }

    /**
     * The newest event, with its position moved on to the present so that viewers can be compared.
     * Empty if nothing has been stored yet.
     */
    public Optional<TelemetryEvent> compute() {
        return compute(Instant.now());
    }

    Optional<TelemetryEvent> compute(Instant now) {
        List<TelemetryPacket> packets;
        InetAddress address;
        synchronized (this) {
            if (events.isEmpty()) {
                return Optional.empty();
            }
            packets = new ArrayList<>(events);
            address = ipAddress;
        }

        TelemetryPacket newest = packets.getLast();
        TelemetryEventRequest last = newest.event;
        Instant timestamp = last.getTimestamp();
        Double position = last.getVideoPosition();
        Double avgJitter = null;
        Double maxJitter = null;

        // Without a position the viewer isn't playing, whatever the older packets say
        if (newest.hasPosition()) {
            packets.removeIf(p -> !p.hasPosition());
            Instant latest = Instant.ofEpochMilli(Math.round(newest.serverReceiveSec() * 1000)).plus(MAX_EXTRAPOLATION);
            timestamp = now.isBefore(latest) ? now : latest;
            EndpointEstimate estimate = estimatePositionNow(
                    uuid, packets, timestamp.toEpochMilli() / 1000.0, MAX_SOURCE_JITTER_SEC, 0.0);
            position = estimate.estimatedPositionNow();
            if (estimate.packetsUsed() > 1) { // a single packet always has none
                avgJitter = estimate.avgQueuingJitterSec();
                maxJitter = estimate.maxQueuingJitterSec();
            }
        }

        return Optional.of(TelemetryEvent.builder()
                .ipAddress(address)
                .avgJitter(avgJitter)
                .maxJitter(maxJitter)
                .request(TelemetryEventRequest.builder()
                        .availHeight(last.getAvailHeight())
                        .availWidth(last.getAvailWidth())
                        .chatNick(last.getChatNick())
                        .chatOpened(last.isChatOpened())
                        .clientBandwidth(last.getClientBandwidth())
                        .currentTime(last.getCurrentTime())
                        .id(uuid)
                        .muted(last.isMuted())
                        .pageFullScreen(last.isPageFullScreen())
                        .rootHeight(last.getRootHeight())
                        .rootWidth(last.getRootWidth())
                        .screenHeight(last.getScreenHeight())
                        .screenWidth(last.getScreenWidth())
                        .streamHeight(last.getStreamHeight())
                        .streamWidth(last.getStreamWidth())
                        .timestamp(timestamp) // the time that the position is for
                        .timeZone(last.getTimeZone())
                        .userAgent(last.getUserAgent())
                        .videoFullScreen(last.isVideoFullScreen())
                        .videoPosition(position)
                        .videoQuality(last.getVideoQuality())
                        .visible(last.isVisible())
                        .build())
                .build());
    }

    /**
     * Estimates current playback position at `serverNowSec` using both source and server timestamps.
     *
     * @param endpointId            Identifier for the endpoint
     * @param packets               Chronologically ordered packets (oldest first, up to 10)
     * @param serverNowSec          Current server timestamp in seconds
     * @param maxSourceJitter       Tolerance for source-side sampling jitter/seeks (e.g., 0.02s)
     * @param knownOneWayLatencySec Network latency to allow for, if it has been measured; otherwise 0
     */
    public static EndpointEstimate estimatePositionNow(
            UUID endpointId,
            List<TelemetryPacket> packets,
            double serverNowSec,
            double maxSourceJitter,
            double knownOneWayLatencySec) {
        if (packets == null || packets.isEmpty()) {
            throw new IllegalArgumentException("At least one packet is required.");
        }

        int n = packets.size();

        // 1. Check continuity on the SOURCE timeline (completely immune to network jitter).
        //    srcOffsets[i] = position - sourceTimestamp
        double[] srcOffsets = new double[n];
        for (int i = 0; i < n; i++) {
            srcOffsets[i] = packets.get(i).positionSec() - packets.get(i).sourceTimestampSec();
        }

        int bestStart = n - 1;
        double cleanSrcOffset = srcOffsets[n - 1];

        for (int start = n - 2; start >= 0; start--) {
            int count = n - start;
            double sum = 0.0;
            for (int i = start; i < n; i++) {
                sum += srcOffsets[i];
            }
            double mean = sum / count;

            double sqErr = 0.0;
            for (int i = start; i < n; i++) {
                double diff = srcOffsets[i] - mean;
                sqErr += diff * diff;
            }
            double rmse = Math.sqrt(sqErr / count);

            if (rmse <= maxSourceJitter) {
                bestStart = start;
                cleanSrcOffset = mean;
            } else {
                // A seek or buffer jump occurred before this point; stop expanding
                break;
            }
        }

        // 2. Across the valid continuous window [bestStart, n - 1], find the packet with the
        //    smallest (serverReceiveSec - sourceTimestampSec). That packet had the lowest
        //    network transit delay and gives the sharpest alignment to server time.
        double minClockPlusLatency = Double.POSITIVE_INFINITY;
        for (int i = bestStart; i < n; i++) {
            TelemetryPacket p = packets.get(i);
            double delta = p.serverReceiveSec() - p.sourceTimestampSec();
            if (delta < minClockPlusLatency) {
                minClockPlusLatency = delta;
            }
        }

        double jitterSum = 0.0;
        double maxJitter = 0.0;
        int count = n - bestStart;

        for (int i = bestStart; i < n; i++) {
            TelemetryPacket p = packets.get(i);
            double delta = p.serverReceiveSec() - p.sourceTimestampSec();
            double jitter = delta - minClockPlusLatency; // Excess delay above the fastest packet
            jitterSum += jitter;
            if (jitter > maxJitter) {
                maxJitter = jitter;
            }
        }

        double avgJitter = jitterSum / count;
        // Subtract known baseline one-way latency (e.g., minRTT / 2) if measured; otherwise 0.0
        double serverOffset = cleanSrcOffset - (minClockPlusLatency - knownOneWayLatencySec);
        double estimatedNow = serverNowSec + serverOffset;
        double lastServerRecv = packets.get(n - 1).serverReceiveSec();

        return new EndpointEstimate(
                endpointId,
                estimatedNow,
                serverOffset,
                n - bestStart,
                serverNowSec - lastServerRecv,
                avgJitter, maxJitter
        );
    }

    public record EndpointEstimate(
            UUID endpointId,
            double estimatedPositionNow,
            double serverOffset,
            int packetsUsed,
            double secondsSinceLastPacket,
            double avgQueuingJitterSec,
            double maxQueuingJitterSec
    ) {}
}
