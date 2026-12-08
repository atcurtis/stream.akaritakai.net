package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = HistoryRequest.HistoryRequestBuilder.class)
public class HistoryRequest {
    String key;
    Integer limit;

    @JsonPOJOBuilder(withPrefix = "")
    public static class HistoryRequestBuilder {
    }
}
