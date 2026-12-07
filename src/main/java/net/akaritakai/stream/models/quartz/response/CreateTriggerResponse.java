package net.akaritakai.stream.models.quartz.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Value;
import net.akaritakai.stream.json.InstantToNumberConverter;
import net.akaritakai.stream.json.NumberToInstantConverter;
import net.akaritakai.stream.models.quartz.KeyEntry;

import java.time.Instant;

@Value
@Builder
@EqualsAndHashCode(callSuper = false)
@JsonDeserialize(builder = CreateTriggerResponse.CreateTriggerResponseBuilder.class)
public class CreateTriggerResponse {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    KeyEntry triggerKey;

    @JsonSerialize(converter = InstantToNumberConverter.class)
    Instant firstFireTime;

    @JsonPOJOBuilder(withPrefix = "")
    public static class CreateTriggerResponseBuilder implements CreateTriggerResponseBuilderMixin {
    }

    private interface CreateTriggerResponseBuilderMixin {
        @JsonDeserialize(converter = NumberToInstantConverter.class)
        CreateTriggerResponseBuilder firstFireTime(Instant firstFireTime);
    }
}
