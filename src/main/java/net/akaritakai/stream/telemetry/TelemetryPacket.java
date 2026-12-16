package net.akaritakai.stream.telemetry;

import net.akaritakai.stream.models.telemetry.TelemetryEventRequest;

import java.time.Instant;
import java.util.Objects;

public final class TelemetryPacket {
    public final TelemetryEventRequest event;
    private final double serverReceiveSec;

    public TelemetryPacket(TelemetryEventRequest event, Instant received) {
        this.event = Objects.requireNonNull(event);
        serverReceiveSec = received.toEpochMilli() / 1000.0;
    }

    /** Whether this has what it takes to estimate a position from. */
    public boolean hasPosition() {
        return !Double.isNaN(positionSec()) && !Double.isNaN(sourceTimestampSec());
    }

    public double positionSec() {
        return event.getVideoPosition() != null ? event.getVideoPosition() : Double.NaN;
    }

    public double sourceTimestampSec() {
        return event.getTimestamp() != null ? event.getTimestamp().toEpochMilli() / 1000.0 : Double.NaN;
    }

    public double serverReceiveSec() {
        return serverReceiveSec;
    }
}
