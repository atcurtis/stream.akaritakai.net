package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Replies reach the client whole, whatever characters they hold. */
@Category(UnitTests.class)
public class AbstractHandlerTest {
    /** Text outside ASCII: an emoji (4 bytes in UTF-8, 2 Java chars) and an accented letter (2 bytes, 1 char). */
    private static final String REPLY = "{\"nickname\":\"👉\",\"title\":\"café\"}";

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static class ReplyHandler extends AbstractHandler<Map> {
        ReplyHandler() {
            super(Map.class, request -> true);
        }

        @Override
        protected void validateRequest(Map request) {
        }

        @Override
        protected void handleAuthorized(HttpServerRequest httpRequest, Map request, HttpServerResponse response) {
            handleSuccess(REPLY, APPLICATION_JSON, response);
        }
    }

    private Vertx vertx;
    private HttpServer server;
    /** Kept here because Vert.x closes a client once it is garbage collected, even during a request. */
    private HttpClient client;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        client = vertx.createHttpClient();
        Router router = Router.router(vertx);
        router.post("/reply").handler(BodyHandler.create()).handler(new ReplyHandler());
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @After
    public void tearDown() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Test
    public void aReplyWithTextOutsideAsciiArrivesWhole() throws Exception {
        HttpClientResponse[] response = new HttpClientResponse[1];
        String body = client
                .request(HttpMethod.POST, server.actualPort(), "localhost", "/reply")
                .compose(request -> request.send("{}"))
                .compose(r -> {
                    response[0] = r;
                    return r.body();
                })
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS)
                .toString(StandardCharsets.UTF_8);
        assertEquals(REPLY, body);
        assertEquals(String.valueOf(REPLY.getBytes(StandardCharsets.UTF_8).length),
                response[0].getHeader(HttpHeaders.CONTENT_LENGTH));
    }
}
