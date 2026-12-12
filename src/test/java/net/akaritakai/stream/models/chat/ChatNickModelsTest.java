package net.akaritakai.stream.models.chat;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.chat.request.ChatJoinRequest;
import net.akaritakai.stream.models.chat.request.ChatRequest;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.models.chat.response.ChatErrorResponse;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(UnitTests.class)
public class ChatNickModelsTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  public void joinCarriesTheClientId() throws Exception {
    ChatRequest r = MAPPER.readValue(
        "{\"requestType\":\"join\",\"nickname\":\"Alice\",\"clientId\":\"abc\"}", ChatRequest.class);
    assertEquals("abc", ((ChatJoinRequest) r).getClientId());
  }

  @Test
  public void sendCarriesTheClientId() throws Exception {
    ChatRequest r = MAPPER.readValue("{\"requestType\":\"send\",\"messageType\":\"TEXT\","
        + "\"nickname\":\"Alice\",\"message\":\"hi\",\"clientId\":\"abc\"}", ChatRequest.class);
    assertEquals("abc", ((ChatSendRequest) r).getClientId());
  }

  @Test
  public void nickInUseIsAnErrorResponse() throws Exception {
    JsonNode json = MAPPER.readTree(MAPPER.writeValueAsString(ChatErrorResponse.nickInUse("Alice")));
    assertEquals("error", json.get("responseType").asText());
    assertEquals("nickInUse", json.get("code").asText());
    assertEquals("Alice", json.get("nickname").asText());
  }
}
