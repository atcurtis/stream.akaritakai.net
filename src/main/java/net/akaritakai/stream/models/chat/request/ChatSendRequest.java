package net.akaritakai.stream.models.chat.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.Value;
import net.akaritakai.stream.json.InetAddressToStringConverter;
import net.akaritakai.stream.json.StringToInetAddressConverter;
import net.akaritakai.stream.json.UuidToNullConverter;
import net.akaritakai.stream.models.chat.ChatMessageType;

import java.net.InetAddress;
import java.util.UUID;


@Value
@Builder
@EqualsAndHashCode(callSuper = false)
@JsonDeserialize(as = ChatSendRequest.class, builder = ChatSendRequest.ChatSendRequestBuilder.class)
public class ChatSendRequest extends ChatRequest {
  ChatMessageType messageType;
  String nickname;
  String message;

  /** A random id the browser tab keeps, so its reloads and reconnects count as one client. */
  @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  @ToString.Exclude
  String clientId;

  @JsonSerialize(converter = InetAddressToStringConverter.class)
  InetAddress source;

  @JsonSerialize(converter = UuidToNullConverter.class)
  UUID uuid;

  @JsonPOJOBuilder(withPrefix = "")
  public static class ChatSendRequestBuilder implements ChatSendRequestBuilderMixin {
  }

  private interface ChatSendRequestBuilderMixin {
    @JsonDeserialize(converter = StringToInetAddressConverter.class)
    ChatSendRequestBuilderMixin source(InetAddress ipAddress);
  }

}
