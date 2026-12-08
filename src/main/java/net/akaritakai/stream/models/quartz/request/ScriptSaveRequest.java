package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = ScriptSaveRequest.ScriptSaveRequestBuilder.class)
public class ScriptSaveRequest {
    String key;
    String group;
    String name;
    String code;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ScriptSaveRequestBuilder {
    }
}
