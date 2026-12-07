package net.akaritakai.stream.models.quartz;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.json.DurationToNumberConverter;
import net.akaritakai.stream.json.InstantToNumberConverter;
import net.akaritakai.stream.json.NumberToDurationConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Value
@Builder
@JsonDeserialize(builder = JobExecution.JobExecutionBuilder.class)
public class JobExecution {

    TriggerEntry trigger;

    CalendarEntry calendar;

    boolean recovering;

    KeyEntry recoveringTriggerKey;

    int refireCount;

    Map<String, String> mergedJobDataMap;

    JobEntry jobDetail;

    String jobInstance;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant fireTime;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant scheduledFireTime;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant previousFireTime;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant nextFireTime;

    String fireInstanceId;

    String result;

    @JsonSerialize(converter = DurationToNumberConverter.class)
    Duration jobRunTime;

    @JsonPOJOBuilder(withPrefix = "")
    public static class JobExecutionBuilder implements JobExecutionBuilderMixin {
    }

    private interface JobExecutionBuilderMixin {

        @JsonDeserialize(converter = NumberToInstantConverter.class)
        JobExecutionBuilder fireTime(Instant fireTime);

        @JsonDeserialize(converter = NumberToInstantConverter.class)
        JobExecutionBuilder scheduledFireTime(Instant scheduledFireTime);

        @JsonDeserialize(converter = NumberToInstantConverter.class)
        JobExecutionBuilder previousFireTime(Instant previousFireTime);

        @JsonDeserialize(converter = NumberToInstantConverter.class)
        JobExecutionBuilder nextFireTime(Instant nextFireTime);

        @JsonDeserialize(converter = NumberToDurationConverter.class)
        JobExecutionBuilder jobRunTime(Duration duration);

    }
}
