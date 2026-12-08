package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = StateDeleteRequest.StateDeleteRequestBuilder.class)
public class StateDeleteRequest {
    String key;
    String name;

    @JsonPOJOBuilder(withPrefix = "")
    public static class StateDeleteRequestBuilder {
    }
}
