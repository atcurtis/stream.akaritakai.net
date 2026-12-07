package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.json.InstantToNumberConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.ScheduleEntry;

import java.time.Instant;
import java.util.Map;

@Value
@Builder
@JsonDeserialize(builder = CreateTriggerRequest.CreateTriggerRequestBuilder.class)
public class CreateTriggerRequest {
    String key;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    KeyEntry triggerKey;
    String description;
    int priority;
    String calendar;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant startAt;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant endAt;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    ScheduleEntry schedule;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    KeyEntry jobKey;
    Map<String, String> jobDataMap;



    @JsonPOJOBuilder(withPrefix = "")
    public static class CreateTriggerRequestBuilder implements CreateTriggerRequestBuilderMixin {
    }

    private interface CreateTriggerRequestBuilderMixin {
        @JsonDeserialize(converter = NumberToInstantConverter.class)
        CreateTriggerRequestBuilder startAt(Instant instant);

        @JsonDeserialize(converter = NumberToInstantConverter.class)
        CreateTriggerRequestBuilder endAt(Instant instant);
    }
}
