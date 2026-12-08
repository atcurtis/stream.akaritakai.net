package net.akaritakai.stream.models.quartz;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.json.InstantToNumberConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;

import java.time.Instant;

@Value
@Builder
@JsonDeserialize(builder = HistoryEntry.HistoryEntryBuilder.class)
public class HistoryEntry {
    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant time;

    KeyEntry trigger;

    /** Null for rows recorded before job keys were stored. */
    KeyEntry job;

    /** FIRED, MISFIRED, or the trigger's completion instruction (e.g. DELETE_TRIGGER, NOOP). */
    String reason;

    String result;

    String error;

    /** How long the job ran, in milliseconds. Only on FIRED rows, once the run has finished. */
    Long durationMs;

    @JsonPOJOBuilder(withPrefix = "")
    public static class HistoryEntryBuilder {
        @JsonDeserialize(converter = NumberToInstantConverter.class)
        public HistoryEntryBuilder time(Instant time) {
            this.time = time;
            return this;
        }
    }
}
