package net.akaritakai.stream.models.quartz.commands;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.ToString;
import lombok.Value;
import net.akaritakai.stream.models.quartz.TaskEntry;

@Value
@Builder
@JsonDeserialize(builder = ExecuteRequest.ExecuteRequestBuilder.class)
public class ExecuteRequest {

    @ToString.Exclude
    String key;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    TaskEntry task;

    /** How long the script may run, in milliseconds; missing means no limit. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    Long timeoutMs;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ExecuteRequestBuilder {
    }
}
