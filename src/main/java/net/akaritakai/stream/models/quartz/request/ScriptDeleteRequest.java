package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = ScriptDeleteRequest.ScriptDeleteRequestBuilder.class)
public class ScriptDeleteRequest {
    String key;
    String group;
    String name;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ScriptDeleteRequestBuilder {
    }
}
