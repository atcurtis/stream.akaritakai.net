package net.akaritakai.stream.handler.info;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.info.LogFetchRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

@Category(UnitTests.class)
public class LogFetchHandlerTest {
    private static LoggerContext logging;

    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;
    private LogFetchHandler handler;
    private Logger logger;
    private ListAppender<ILoggingEvent> log;

    /** Before the methods run in parallel: while SLF4J starts up, other threads get a stand-in logger. */
    @BeforeClass
    public static void startLogging() {
        logging = (LoggerContext) LoggerFactory.getILoggerFactory();
    }

    @Before
    public void setUp() throws Exception {
        logger = logging.getLogger(LogFetchHandler.class);
        logger.setLevel(Level.INFO);
        log = new ListAppender<>();
        log.start();
        logger.addAppender(log);

        vertx = Vertx.vertx();
        handler = new LogFetchHandler(vertx, request -> "secret".equals(((LogFetchRequest) request).getKey()));
        Router router = Router.router(vertx);
        router.post("/log/fetch").handler(BodyHandler.create()).handler(handler);
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        client = vertx.createHttpClient();
    }

    @After
    public void tearDown() throws Exception {
        logger.detachAppender(log);
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    /** Posts with key; body collects the response as it streams in, from its first chunk. */
    private HttpClientResponse post(String key, StringBuffer body) throws Exception {
        return client.request(HttpMethod.POST, server.actualPort(), "localhost", "/log/fetch")
                .compose(request -> request.send("{\"key\":\"" + key + "\"}"))
                .onSuccess(response -> response.handler((Buffer chunk) -> body.append(chunk.toString())))
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static void waitUntil(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    @Test
    public void answersBeforeAnyLogOutput() throws Exception {
        StringBuffer body = new StringBuffer();
        HttpClientResponse response = post("secret", body);
        assertEquals(200, response.statusCode());
        Thread.sleep(200);
        assertEquals("", body.toString());
    }

    @Test
    public void streamsOnlyLogOutput() throws Exception {
        StringBuffer body = new StringBuffer();
        post("secret", body);
        vertx.runOnContext(ignored -> handler.acceptLog("hello\n".getBytes(UTF_8)));
        waitUntil("log output", () -> body.length() > 0);
        Thread.sleep(100);
        assertEquals("hello\n", body.toString());
    }

    @Test
    public void doesNotLogTheListenerAtInfo() throws Exception {
        post("secret", new StringBuffer());
        Thread.sleep(100);
        for (ILoggingEvent event : log.list) {
            assertFalse(event.getFormattedMessage(),
                    event.getLevel().isGreaterOrEqual(Level.INFO) && event.getFormattedMessage().contains("log listener"));
        }
    }
}
