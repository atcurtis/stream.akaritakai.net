package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = ScriptLoadRequest.ScriptLoadRequestBuilder.class)
public class ScriptLoadRequest {
    String key;
    String group;
    String name;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ScriptLoadRequestBuilder {
    }
}
