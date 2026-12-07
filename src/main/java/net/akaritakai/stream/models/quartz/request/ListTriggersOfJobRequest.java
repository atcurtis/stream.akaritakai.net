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
@JsonDeserialize(builder = ListTriggersOfJobRequest.ListTriggersOfJobRequestBuilder.class)
public class ListTriggersOfJobRequest {
    String key;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    Set<KeyEntry> jobKeys;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ListTriggersOfJobRequestBuilder {
    }
}
