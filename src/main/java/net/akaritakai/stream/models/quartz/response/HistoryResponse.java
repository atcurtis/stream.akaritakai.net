package net.akaritakai.stream.models.quartz.response;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.HistoryEntry;
import java.util.List;

@Value
@Builder
@JsonDeserialize(builder = HistoryResponse.HistoryResponseBuilder.class)
public class HistoryResponse {
    List<HistoryEntry> events;

    @JsonPOJOBuilder(withPrefix = "")
    public static class HistoryResponseBuilder {
    }
}
