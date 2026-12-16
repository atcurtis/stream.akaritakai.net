package net.akaritakai.stream.models.chat.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Value;


/** A request the server refused, e.g. a nick another viewer is using. */
@Value
@Builder
@EqualsAndHashCode(callSuper = false)
@JsonDeserialize(as = ChatErrorResponse.class, builder = ChatErrorResponse.ChatErrorResponseBuilder.class)
public class ChatErrorResponse extends ChatResponse {
  public static final String NICK_IN_USE = "nickInUse";

  String code;
  @JsonInclude(JsonInclude.Include.NON_NULL) String nickname;
  String message;

  public static ChatErrorResponse nickInUse(String nickname) {
    return builder().code(NICK_IN_USE).nickname(nickname)
        .message("That nick is in use, choose another.").build();
  }

  @JsonPOJOBuilder(withPrefix = "")
  public static class ChatErrorResponseBuilder {
  }
}
