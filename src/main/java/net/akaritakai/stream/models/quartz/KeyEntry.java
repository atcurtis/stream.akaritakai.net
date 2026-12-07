package net.akaritakai.stream.models.quartz;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import org.quartz.JobKey;
import org.quartz.TriggerKey;

import java.util.Optional;

@Value
@Builder
@JsonDeserialize(builder = KeyEntry.KeyEntryBuilder.class)
public class KeyEntry {
    @JsonInclude(JsonInclude.Include.NON_NULL) String name;

    String group;

    public JobKey toJobKey() {
        return group == null ? JobKey.jobKey(name) : JobKey.jobKey(name, group);
    }

    public TriggerKey toTriggerKey() {
        return group == null ? TriggerKey.triggerKey(name) : TriggerKey.triggerKey(name, group);
    }

    public static KeyEntry fromJobKey(JobKey key) {
        KeyEntryBuilder builder = builder().name(key.getName());
        Optional.ofNullable(key.getGroup()).ifPresent(builder::group);
        return builder.build();
    }
    public static KeyEntry fromTriggerKey(TriggerKey key) {
        KeyEntryBuilder builder = builder().name(key.getName());
        Optional.ofNullable(key.getGroup()).ifPresent(builder::group);
        return builder.build();
    }

    @JsonPOJOBuilder(withPrefix = "")
    public static class KeyEntryBuilder {
    }
}
