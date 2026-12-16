package net.akaritakai.stream.handler.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.lang.management.ManagementFactory;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.management.ObjectName;
import javax.management.StandardEmitterMBean;
import net.akaritakai.stream.CheckAuthImpl;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.scheduling.ChatEnableJobTest.FakeChat;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** POST /chat/emoji/delete removes a custom emoji through the chat manager. */
@Category(UnitTests.class)
public class ChatDeleteEmojiHandlerTest {
    /** A chat manager whose custom emojis are a set of names. */
    public static class EmojiChat extends FakeChat {
        final Set<String> emojis = ConcurrentHashMap.newKeySet();

        @Override
        public boolean removeCustomEmoji(String token) {
            return emojis.remove(token);
        }
    }

    private Vertx vertx;
    private HttpServer server;
    /** Kept here because Vert.x closes a client once it is garbage collected, even during a request. */
    private HttpClient client;
    private ObjectName name;
    private EmojiChat chat;

    @Before
    public void setUp() throws Exception {
        name = new ObjectName("net.akaritakai.stream:type=ChatDeleteEmojiHandlerTest,id=" + UUID.randomUUID());
        chat = new EmojiChat();
        chat.emojis.add(":wave:");
        ManagementFactory.getPlatformMBeanServer()
                .registerMBean(new StandardEmitterMBean(chat, ChatManagerMBean.class, chat), name);
        vertx = Vertx.vertx();
        client = vertx.createHttpClient();
        Router router = Router.router(vertx);
        router.post("/chat/emoji/delete").handler(BodyHandler.create())
                .handler(new ChatDeleteEmojiHandler(name, vertx, new CheckAuthImpl("secret")));
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @After
    public void tearDown() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        ManagementFactory.getPlatformMBeanServer().unregisterMBean(name);
    }

    private record Reply(int status, String body) {
    }

    private Reply post(String body) throws Exception {
        HttpClientResponse[] response = new HttpClientResponse[1];
        Buffer buffer = client
                .request(HttpMethod.POST, server.actualPort(), "localhost", "/chat/emoji/delete")
                .compose(request -> request.send(body))
                .compose(r -> {
                    response[0] = r;
                    return r.body();
                })
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        return new Reply(response[0].statusCode(), buffer.toString());
    }

    @Test
    public void deletesTheNamedEmoji() throws Exception {
        Reply reply = post("{\"key\":\"secret\",\"name\":\":wave:\"}");
        assertEquals(200, reply.status());
        assertEquals("Deleted :wave:", reply.body());
        assertFalse(chat.emojis.contains(":wave:"));
    }

    @Test
    public void anUnknownEmojiIsNotFound() throws Exception {
        Reply reply = post("{\"key\":\"secret\",\"name\":\":nope:\"}");
        assertEquals(404, reply.status());
        assertEquals("No custom emoji :nope:", reply.body());
    }

    @Test
    public void aWrongKeyDeletesNothing() throws Exception {
        assertEquals(401, post("{\"key\":\"wrong\",\"name\":\":wave:\"}").status());
        assertTrue(chat.emojis.contains(":wave:"));
    }

    @Test
    public void aNameWithoutColonsIsInvalid() throws Exception {
        assertEquals(400, post("{\"key\":\"secret\",\"name\":\"wave\"}").status());
        assertTrue(chat.emojis.contains(":wave:"));
    }
}
