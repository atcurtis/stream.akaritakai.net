package net.akaritakai.stream.models.chat;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.json.*;

import java.net.InetAddress;
import java.util.UUID;


@Value
@Builder
@JsonDeserialize(builder = ChatMessage.ChatMessageBuilder.class)
public class ChatMessage {
  ChatSequence sequence;
  ChatMessageType messageType;
  String nickname;
  /** The CSS colour to show the nick in. */
  String nickColor;
  String message;
  Long timestamp;
  @JsonSerialize(converter = InetAddressToStringConverter.class)
  InetAddress source;
  ChatTarget target;
  @JsonSerialize(converter = UuidToNullConverter.class)
  UUID uuid;

  /** This message as it may be sent out: without who it was for, and with the sender's address only for an admin. */
  public ChatMessage forDelivery(boolean admin) {
    return builder()
        .sequence(sequence)
        .messageType(messageType)
        .nickname(nickname)
        .nickColor(nickColor)
        .message(message)
        .timestamp(timestamp)
        .source(admin ? source : null)
        .build();
  }

  @JsonPOJOBuilder(withPrefix = "")
  public static class ChatMessageBuilder implements ChatMessageBuilderMixin {
  }

  private interface ChatMessageBuilderMixin {
    @JsonDeserialize(converter = StringToInetAddressConverter.class)
    ChatMessageBuilder source(InetAddress ipAddress);
  }
}
