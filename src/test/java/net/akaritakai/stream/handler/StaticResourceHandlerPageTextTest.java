package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Web pages are served with the config's pageText filled in; other files are served as they are. */
@Category(UnitTests.class)
public class StaticResourceHandlerPageTextTest {
    private static final String PAGE =
            "<!DOCTYPE html>\n<html><head><title>Movie &amp; Night</title></head><body>—</body></html>\n";

    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.route("/*").handler(new StaticResourceHandler(vertx.getOrCreateContext())
                .setWebRoot("/static-test")
                .setPageText(Map.of("viewerTitle", "Movie & Night"))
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

    private Reply request(HttpMethod method, String path, String ifModifiedSince) throws Exception {
        return client.request(method, server.actualPort(), "localhost", path)
                .compose(request -> {
                    if (ifModifiedSince != null) {
                        request.putHeader(HttpHeaders.IF_MODIFIED_SINCE, ifModifiedSince);
                    }
                    return request.send();
                })
                .compose(r -> r.body().map(b -> new Reply(r, b.toString(StandardCharsets.UTF_8))))
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Test(timeout = 30_000)
    public void aPageIsServedWithItsTextFilledIn() throws Exception {
        Reply reply = request(HttpMethod.GET, "/page.html", null);
        assertEquals(200, reply.response().statusCode());
        assertEquals(PAGE, reply.body());
        assertEquals(String.valueOf(PAGE.getBytes(StandardCharsets.UTF_8).length),
                reply.response().getHeader(HttpHeaders.CONTENT_LENGTH));
        assertEquals("text/html;charset=UTF-8", reply.response().getHeader(HttpHeaders.CONTENT_TYPE));
    }

    @Test(timeout = 30_000)
    public void aPageIsNoOlderThanTheServer() throws Exception {
        String lastModified = request(HttpMethod.GET, "/page.html", null).response()
                .getHeader(HttpHeaders.LAST_MODIFIED);
        long millis = ZonedDateTime.parse(lastModified, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
        long start = ManagementFactory.getRuntimeMXBean().getStartTime();
        assertTrue(lastModified, millis >= start / 1000 * 1000);
    }

    @Test(timeout = 30_000)
    public void anUnchangedPageGetsNotModified() throws Exception {
        String lastModified = request(HttpMethod.GET, "/page.html", null).response()
                .getHeader(HttpHeaders.LAST_MODIFIED);
        assertEquals(304, request(HttpMethod.GET, "/page.html", lastModified).response().statusCode());
    }

    @Test(timeout = 30_000)
    public void aHeadRequestGivesTheLengthWithoutTheBody() throws Exception {
        Reply reply = request(HttpMethod.HEAD, "/page.html", null);
        assertEquals(200, reply.response().statusCode());
        assertEquals("", reply.body());
        assertEquals(String.valueOf(PAGE.getBytes(StandardCharsets.UTF_8).length),
                reply.response().getHeader(HttpHeaders.CONTENT_LENGTH));
    }

    @Test(timeout = 30_000)
    public void otherFilesAreServedAsTheyAre() throws Exception {
        assertEquals("${viewerTitle}\n", request(HttpMethod.GET, "/literal.txt", null).body());
    }
}
