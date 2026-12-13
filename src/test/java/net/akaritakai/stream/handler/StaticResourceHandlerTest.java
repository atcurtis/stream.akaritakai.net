package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Static files are served whole, and byte ranges of them are served exactly and completely. */
@Category(UnitTests.class)
public class StaticResourceHandlerTest {
    /** The content of {@code static-test/range.txt} on the test classpath. */
    private static final String FILE = "0123456789abcdefghijklmnopqrstuvwxyz";

    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.route("/*").handler(new StaticResourceHandler(vertx.getOrCreateContext())
                .setWebRoot("/static-test")
                .setEnableRangeSupport(true));
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        client = vertx.createHttpClient();
    }

    @After
    public void tearDown() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private record Reply(HttpClientResponse response, String body) {}

    /** Bounded, so a response that never ends fails the test rather than hanging the build. */
    private Reply get(String range) throws Exception {
        return client.request(HttpMethod.GET, server.actualPort(), "localhost", "/range.txt")
                .compose(request -> {
                    if (range != null) {
                        request.putHeader("Range", range);
                    }
                    return request.send();
                })
                .compose(r -> r.body().map(b -> new Reply(r, b.toString(StandardCharsets.UTF_8))))
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static void assertPartial(Reply reply, int first, int last) {
        assertEquals(206, reply.response().statusCode());
        assertEquals(FILE.substring(first, last + 1), reply.body());
        assertEquals(String.valueOf(last + 1 - first), reply.response().getHeader(HttpHeaders.CONTENT_LENGTH));
        assertEquals("bytes " + first + "-" + last + "/" + FILE.length(),
                reply.response().getHeader(HttpHeaders.CONTENT_RANGE));
    }

    @Test(timeout = 30_000)
    public void aWholeFileIsServed() throws Exception {
        Reply reply = get(null);
        assertEquals(200, reply.response().statusCode());
        assertEquals(FILE, reply.body());
        assertEquals(String.valueOf(FILE.length()), reply.response().getHeader(HttpHeaders.CONTENT_LENGTH));
    }

    @Test(timeout = 30_000)
    public void aRangeAtTheStartIsServedAndEnds() throws Exception {
        assertPartial(get("bytes=0-9"), 0, 9);
    }

    @Test(timeout = 30_000)
    public void aRangeInTheMiddleIsServedAndEnds() throws Exception {
        assertPartial(get("bytes=10-19"), 10, 19);
    }

    @Test(timeout = 30_000)
    public void anOpenRangeIsServedToTheEndOfTheFile() throws Exception {
        assertPartial(get("bytes=30-"), 30, FILE.length() - 1);
    }

    @Test(timeout = 30_000)
    public void aRangePastTheEndOfTheFileIsClampedToIt() throws Exception {
        assertPartial(get("bytes=30-1000"), 30, FILE.length() - 1);
    }
}
