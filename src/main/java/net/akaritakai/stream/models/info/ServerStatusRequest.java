package net.akaritakai.stream.models.info;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = ServerStatusRequest.ServerStatusRequestBuilder.class)
public class ServerStatusRequest {
    String key;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ServerStatusRequestBuilder {
    }
}
