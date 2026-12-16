package net.akaritakai.stream.models.chat.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

/** POST /chat/emoji/delete: removes the custom emoji with this name, e.g. ":wave:". */
@Value
@Builder
@JsonDeserialize(builder = ChatDeleteEmojiRequest.ChatDeleteEmojiRequestBuilder.class)
public class ChatDeleteEmojiRequest {
    String key;
    String name;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ChatDeleteEmojiRequestBuilder {
    }
}
