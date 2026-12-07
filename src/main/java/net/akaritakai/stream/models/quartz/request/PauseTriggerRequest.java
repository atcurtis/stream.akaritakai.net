package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.KeyEntry;

import java.util.Set;

@Value
@Builder
@JsonDeserialize(builder = PauseTriggerRequest.PauseTriggerRequestBuilder.class)
public class PauseTriggerRequest {
    String key;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    Set<KeyEntry> triggerKeys;

    @JsonPOJOBuilder(withPrefix = "")
    public static class PauseTriggerRequestBuilder {
    }
}
