package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.FileSystemAccess;
import io.vertx.ext.web.handler.StaticHandler;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

/** The router's failure handler: a client hanging up is not an error; real failures still are. */
@Category(UnitTests.class)
public class RouterFailureHandlerTest {
    private Vertx vertx;
    private HttpServer server;
    private ListAppender<ILoggingEvent> log;
    private Logger logger;
    private CompletableFuture<Throwable> handled;
    private Path webRoot;
    private static LoggerContext logging;

    /** Before the methods run in parallel: while SLF4J starts up, other threads get a stand-in logger. */
    @BeforeClass
    public static void startLogging() {
        logging = (LoggerContext) LoggerFactory.getILoggerFactory();
    }

    @Before
    public void setUp() throws Exception {
        logger = logging.getLogger(RouterFailureHandler.class);
        logger.setLevel(Level.DEBUG);
        log = new ListAppender<>();
        log.start();
        logger.addAppender(log);
        handled = new CompletableFuture<>();

        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        RouterFailureHandler failureHandler = new RouterFailureHandler();
        router.route().failureHandler(ctx -> {
            failureHandler.handle(ctx);
            handled.complete(ctx.failure());
        });
        // A file big enough that the client hangs up while it is still being sent, as a browser does.
        webRoot = Files.createTempDirectory("router-failure");
        Files.write(webRoot.resolve("big.html"), new byte[32 * 1024 * 1024]);
        router.get("/hang-up/*").handler(StaticHandler.create(FileSystemAccess.ROOT, webRoot.toString()));
        router.get("/fail-after-head").handler(ctx -> {
            ctx.response().setChunked(true).write("partial response\n");
            ctx.fail(new IllegalStateException("boom after head"));
        });
        router.get("/fail-before-head").handler(ctx -> ctx.fail(new IllegalStateException("boom before head")));
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @After
    public void tearDown() throws Exception {
        logger.detachAppender(log);
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        Files.deleteIfExists(webRoot.resolve("big.html"));
        Files.deleteIfExists(webRoot);
    }

    /** Sends a GET, reads the first bytes of the reply, and returns them; closeEarly hangs up after that. */
    private String get(String path, boolean closeEarly) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", server.actualPort())) {
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[4096];
            int read = in.read(buffer);
            String head = new String(buffer, 0, Math.max(read, 0), StandardCharsets.UTF_8);
            if (!closeEarly) {
                handled.get(10, TimeUnit.SECONDS);
            }
            return head;
        }
    }

    private List<ILoggingEvent> events(Level level, String path) {
        // Test methods run in parallel through the same logger, so only this request's events count.
        return log.list.stream().filter(e -> e.getLevel() == level && e.getFormattedMessage().contains(path))
                .toList();
    }

    @Test
    public void aClientHangingUpIsLoggedAtDebugNotAsAnError() throws Exception {
        assertTrue(get("/hang-up/big.html", true).startsWith("HTTP/1.1 200"));
        // Which failure the hang-up gives depends on timing: Vert.x's "Connection was closed", an IOException
        // such as "Broken pipe" or "Connection reset by peer", or Netty's ClosedChannelException.
        handled.get(10, TimeUnit.SECONDS);
        assertEquals(List.of(), events(Level.ERROR, "/hang-up"));
        assertEquals(1, events(Level.DEBUG, "/hang-up").size());
    }

    @Test
    public void aFailureAfterTheHeadIsSentIsStillAnError() throws Exception {
        get("/fail-after-head", false);

        List<ILoggingEvent> errors = events(Level.ERROR, "/fail-after-head");
        assertEquals(1, errors.size());
        assertEquals("boom after head", errors.get(0).getThrowableProxy().getMessage());
    }

    @Test
    public void aFailureBeforeTheHeadIsSentGetsA500() throws Exception {
        String reply = get("/fail-before-head", false);

        assertTrue(reply, reply.startsWith("HTTP/1.1 500"));
        assertEquals(List.of(), events(Level.ERROR, "/fail-before-head"));
    }
}
