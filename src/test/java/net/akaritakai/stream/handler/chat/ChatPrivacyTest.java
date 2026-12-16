package net.akaritakai.stream.handler.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Vertx;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import io.vertx.ext.web.Router;
import net.akaritakai.stream.CheckAuthImpl;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.chat.ChatManager;
import net.akaritakai.stream.models.chat.request.ChatJoinRequest;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Who can read private messages, and that viewers never get ids or addresses. Uses real connections. */
@Category(UnitTests.class)
public class ChatPrivacyTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String KEY = "test-key";

  private final Vertx vertx = Vertx.vertx();
  private final ChatManager manager = new ChatManager(null, null, null);
  private ObjectName name;
  private WebSocketClient client;
  private int port;

  @Before
  public void start() throws Exception {
    name = new ObjectName("test:type=ChatManager,id=" + UUID.randomUUID());
    ManagementFactory.getPlatformMBeanServer().registerMBean(manager, name);
    try {
      manager.enableChat();
    } catch (RuntimeException e) {
      assertTrue("no schedule manager to tell, which is fine", manager.isEnabled());
    }
    Router router = Router.router(vertx);
    router.get("/chat").handler(new ChatClientHandler(vertx, name, manager.nicks(), new CheckAuthImpl(KEY)));
    port = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
        .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS).actualPort();
    client = vertx.createWebSocketClient();
  }

  @After
  public void stop() throws Exception {
    vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    ManagementFactory.getPlatformMBeanServer().unregisterMBean(name);
  }

  private final class Tab {
    final String id = UUID.randomUUID().toString();
    final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    final WebSocket socket;

    Tab() throws Exception {
      socket = client.connect(port, "127.0.0.1", "/chat")
          .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
      socket.textMessageHandler(received::add);
    }

    private void write(Map<String, String> request) throws Exception {
      socket.writeTextMessage(MAPPER.writeValueAsString(request));
    }

    /** Joins, and returns the reply as it was sent: everything this tab may see so far. */
    String join(String nick) throws Exception {
      received.clear();
      write(Map.of("requestType", "join", "nickname", nick, "clientId", id));
      return next("status");
    }

    String joinWithKey(String key) throws Exception {
      received.clear();
      write(Map.of("requestType", "join", "key", key));
      return next("status");
    }

    void say(String nick, String message) throws Exception {
      write(Map.of("requestType", "send", "messageType", "TEXT", "nickname", nick, "clientId", id, "message", message));
    }

    String next(String type) throws Exception {
      for (;;) {
        String text = received.poll(10, TimeUnit.SECONDS);
        assertTrue("nothing received", text != null);
        if (type.equals(MAPPER.readTree(text).get("responseType").asText())) {
          return text;
        }
      }
    }
  }

  private static List<String> messages(String status) throws Exception {
    return Stream.of(MAPPER.readTree(status).get("messages"))
        .flatMap(m -> m.findValuesAsText("message").stream()).toList();
  }

  @Test
  public void aPrivateMessageStaysWithItsTabsWhoeverTakesTheirNicks() throws Exception {
    Tab alice = new Tab();
    Tab bob = new Tab();
    Tab carol = new Tab();
    alice.join("Alice");
    bob.join("Bob");
    carol.join("Carol");

    alice.say("Alice", "/msg bOB secret"); // ignoring case
    assertEquals("secret", MAPPER.readTree(bob.next("message")).get("message").get("message").asText());
    alice.next("message");

    assertEquals("Bob keeps it under another nick", List.of("secret"), messages(bob.join("Rob")));
    assertEquals("the new Bob can't see it", List.of(), messages(carol.join("Bob")));
    assertEquals(List.of("secret"), messages(alice.join("Alicia")));
    assertEquals("nor can the new Alice", List.of(), messages(carol.join("Alice")));
    assertTrue("nothing was sent to Carol live", carol.received.isEmpty());
  }

  @Test
  public void aMessageToANickNobodyHasIsNotKeptForTheNextToTakeIt() throws Exception {
    Tab alice = new Tab();
    alice.join("Alice");
    alice.say("Alice", "/msg Bob secret");
    assertTrue(alice.next("message").contains("Nobody is using the nick Bob"));
    assertEquals(List.of(), messages(new Tab().join("Bob")));
  }

  @Test
  public void joiningWithANickThatIsNotAllowedGivesNoNick() throws Exception {
    Tab alice = new Tab();
    alice.join("Alice");
    for (String nick : List.of(":emote:", "_Bob", "a nick", "x".repeat(26))) {
      new Tab().join(nick);
      assertNull(nick, manager.nicks().holder(nick));
    }
    alice.say("Alice", "/msg :emote: secret");
    assertTrue(alice.next("message").contains("Nobody is using the nick emote"));
  }

  @Test
  public void viewersNeverGetIdsOrAddresses() throws Exception {
    Tab alice = new Tab();
    Tab bob = new Tab();
    alice.join("Alice");
    bob.join("Bob");
    alice.say("Alice", "/me waves");
    String live = bob.next("message");
    alice.next("message");
    alice.say("Alice", "/msg Bob secret");
    String direct = bob.next("message");
    for (String text : List.of(live, direct, bob.join("Bob"), alice.join("Alice"), new Tab().joinWithKey("wrong"))) {
      assertFalse(text, text.contains("127.0.0.1"));
      assertFalse(text, text.contains(alice.id));
      assertFalse(text, text.contains(bob.id));
    }
  }

  @Test
  public void theDashboardGetsAddressesButNoIdsOrPrivateMessages() throws Exception {
    Tab alice = new Tab();
    Tab bob = new Tab();
    Tab dashboard = new Tab();
    alice.join("Alice");
    bob.join("Bob");
    dashboard.joinWithKey(KEY);
    alice.say("Alice", "/msg Bob secret");
    bob.next("message");
    alice.say("Alice", "/me waves");
    String live = dashboard.next("message");
    JsonNode message = MAPPER.readTree(live).get("message");
    assertEquals("the private message was left out", "Alice", message.get("nickname").asText().replaceAll("[^A-Za-z]", ""));
    assertEquals("127.0.0.1", message.get("source").asText());

    String history = new Tab().joinWithKey(KEY);
    assertTrue(history, history.contains("127.0.0.1"));
    for (String text : List.of(live, history)) {
      assertFalse(text, text.contains("secret"));
      assertFalse(text, text.contains(alice.id));
    }
  }

  private static String color(String text) throws Exception {
    return MAPPER.readTree(text).get("message").get("nickColor").asText();
  }

  @Test
  public void aTabKeepsItsColorAndTheNextToTakeItsNickGetsAnother() throws Exception {
    Tab alice = new Tab();
    alice.join("Alice");
    alice.say("Alice", "/me says hello");
    String color = color(alice.next("message"));
    alice.say("Alicia", "/me has a new nick");
    assertEquals(color, color(alice.next("message")));
    alice.say("Alicia", "/msg Alicia hello me");
    assertEquals(color, color(alice.next("message")));

    Tab carol = new Tab();
    carol.say("Alice", "/me says hello");
    assertNotEquals(color, color(carol.next("message")));
  }

  @Test
  public void aConnectionGetsOneTryAtTheKey() throws Exception {
    Tab alice = new Tab();
    alice.join("Alice");
    alice.say("Alice", "/me waves");
    alice.next("message");
    Tab guesser = new Tab();
    guesser.joinWithKey("wrong");
    assertFalse(guesser.joinWithKey(KEY).contains("127.0.0.1"));
  }

  @Test
  public void idsAndKeysAreNotLogged() {
    assertFalse(ChatJoinRequest.builder().clientId("tab-id").key("the-key").build().toString().matches(".*(tab-id|the-key).*"));
    assertFalse(ChatSendRequest.builder().clientId("tab-id").build().toString().contains("tab-id"));
  }
}
