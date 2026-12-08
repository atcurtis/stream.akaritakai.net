package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.KeyEntry;
import java.util.Set;

@Value
@Builder
@JsonDeserialize(builder = DeleteTriggerRequest.DeleteTriggerRequestBuilder.class)
public class DeleteTriggerRequest {
    String key;
    Set<KeyEntry> triggerKeys;

    @JsonPOJOBuilder(withPrefix = "")
    public static class DeleteTriggerRequestBuilder {
    }
}
