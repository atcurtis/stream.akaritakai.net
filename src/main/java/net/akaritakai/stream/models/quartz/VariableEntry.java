package net.akaritakai.stream.models.quartz;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@JsonDeserialize(builder = VariableEntry.VariableEntryBuilder.class)
public class VariableEntry {
    String name;
    String type;
    String value;
    boolean editable;

    @JsonPOJOBuilder(withPrefix = "")
    public static class VariableEntryBuilder {
    }
}
