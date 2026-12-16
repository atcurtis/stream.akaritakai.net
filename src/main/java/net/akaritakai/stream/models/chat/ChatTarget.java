package net.akaritakai.stream.models.chat;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.ToString;
import lombok.Value;
import net.akaritakai.stream.json.InetAddressToStringConverter;
import net.akaritakai.stream.json.UuidToNullConverter;

import java.net.InetAddress;
import java.util.Set;
import java.util.UUID;

@Value
@Builder
@JsonDeserialize(builder = ChatTarget.ChatTargetBuilder.class)
public class ChatTarget {

    /**
     * The clients that may see the message: the tabs that held its nicks when it was sent, whoever holds them now.
     * Empty for nobody. These are secrets, because knowing one is enough to read its messages.
     */
    @JsonIgnore
    @ToString.Exclude
    Set<String> clients;

    @JsonSerialize(converter = InetAddressToStringConverter.class)
    InetAddress source;

    @JsonSerialize(converter = UuidToNullConverter.class)
    UUID uuid;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ChatTargetBuilder {
    }
}
