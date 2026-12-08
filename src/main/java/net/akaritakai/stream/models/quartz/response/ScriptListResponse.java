package net.akaritakai.stream.models.quartz.response;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.KeyEntry;
import java.util.List;

@Value
@Builder
@JsonDeserialize(builder = ScriptListResponse.ScriptListResponseBuilder.class)
public class ScriptListResponse {
    List<KeyEntry> scripts;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ScriptListResponseBuilder {
    }
}
