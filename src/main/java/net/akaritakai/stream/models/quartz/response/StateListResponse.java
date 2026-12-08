package net.akaritakai.stream.models.quartz.response;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.VariableEntry;
import java.util.List;

@Value
@Builder
@JsonDeserialize(builder = StateListResponse.StateListResponseBuilder.class)
public class StateListResponse {
    List<VariableEntry> variables;

    @JsonPOJOBuilder(withPrefix = "")
    public static class StateListResponseBuilder {
    }
}
