package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = StateSetRequest.StateSetRequestBuilder.class)
public class StateSetRequest {
    String key;
    String name;
    String type;
    String value;

    @JsonPOJOBuilder(withPrefix = "")
    public static class StateSetRequestBuilder {
    }
}
