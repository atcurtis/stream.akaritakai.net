package net.akaritakai.stream.handler.info;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.info.ServerStats;
import net.akaritakai.stream.models.info.ServerStatusRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ServerStatusHandlerTest {
    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;
    private final AtomicInteger samples = new AtomicInteger();
    /** Whether each sample differs from the last (its uptime counts up), or every sample is the same. */
    private volatile boolean changing = true;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.post("/server/status").handler(BodyHandler.create()).handler(new ServerStatusHandler(vertx,
                request -> "secret".equals(((ServerStatusRequest) request).getKey()),
                () -> {
                    int n = samples.incrementAndGet();
                    return new ServerStats(1, -1, 2, 3, 4, 5, changing ? n : 6, "t");
                }, 50));
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        client = vertx.createHttpClient();
    }

    @After
    public void tearDown() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    /** Posts with key; body collects the response as it streams in, from its first chunk. */
    private HttpClientResponse post(String key, StringBuffer body) throws Exception {
        return client.request(HttpMethod.POST, server.actualPort(), "localhost", "/server/status")
                .compose(request -> request.send("{\"key\":\"" + key + "\"}"))
                .onSuccess(response -> response.handler((Buffer chunk) -> body.append(chunk.toString())))
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static void waitUntil(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    @Test
    public void refusesAWrongKey() throws Exception {
        HttpClientResponse response = post("wrong", new StringBuffer());
        assertEquals(401, response.statusCode());
        Thread.sleep(300);
        assertEquals(0, samples.get());
    }

    @Test
    public void streamsASampleStraightAwayAndThenPeriodically() throws Exception {
        StringBuffer body = new StringBuffer();
        HttpClientResponse response = post("secret", body);
        assertEquals(200, response.statusCode());
        assertEquals("application/x-ndjson", response.getHeader("content-type"));
        assertEquals("no-store", response.getHeader("cache-control"));
        waitUntil("three samples", () -> body.toString().split("\n", -1).length > 3);
        String[] lines = body.toString().split("\n");
        ObjectMapper mapper = new ObjectMapper();
        for (int i = 0; i < 3; i++) {
            JsonNode sample = mapper.readTree(lines[i]);
            assertEquals(3, sample.get("threads").asInt());
        }
    }

    @Test
    public void skipsASampleThatIsTheSameAsTheLastOneSent() throws Exception {
        changing = false;
        StringBuffer body = new StringBuffer();
        HttpClientResponse response = post("secret", body);
        assertEquals(200, response.statusCode());
        waitUntil("several samples", () -> samples.get() >= 5);
        assertEquals("{\"heapUsed\":1,\"heapMax\":-1,\"nonHeapUsed\":2,\"threads\":3,\"gcCount\":4,\"gcTimeMs\":5,"
                + "\"uptimeMs\":6,\"version\":\"t\"}\n", body.toString());
    }

    @Test
    public void stopsSamplingWhenTheClientGoesAway() throws Exception {
        HttpClientResponse response = post("secret", new StringBuffer());
        waitUntil("two samples", () -> samples.get() >= 2);
        response.request().connection().close();
        Thread.sleep(200);
        int afterClose = samples.get();
        Thread.sleep(300);
        assertEquals(afterClose, samples.get());
    }
}
