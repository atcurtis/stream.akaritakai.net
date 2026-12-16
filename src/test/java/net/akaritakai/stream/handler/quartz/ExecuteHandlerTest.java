package net.akaritakai.stream.handler.quartz;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.script.ScriptManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** The Script tab's runs: on their own threads, for no longer than their timeout. */
@Category(UnitTests.class)
public class ExecuteHandlerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient client = HttpClient.newHttpClient();
    private Vertx vertx;
    private int port;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.post().handler(BodyHandler.create(false));
        router.post("/execute").handler(new ExecuteHandler(vertx, request -> true, new ScriptManager()));
        // As the dashboard's other requests do their work.
        router.get("/other").handler(event -> vertx.executeBlocking(() -> "done")
                .onSuccess(event.response()::end));
        port = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS).actualPort();
    }

    @After
    public void tearDown() {
        vertx.close();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private CompletableFuture<HttpResponse<String>> execute(String code, Long timeoutMs) {
        ObjectNode body = JSON.createObjectNode().put("key", "k");
        body.putObject("task").put("name", "execute-test").put("code", code);
        if (timeoutMs != null) {
            body.put("timeoutMs", timeoutMs);
        }
        return client.sendAsync(request("/execute").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode result(String code, Long timeoutMs) throws Exception {
        HttpResponse<String> response = execute(code, timeoutMs).get(15, TimeUnit.SECONDS);
        assertEquals(response.body(), 200, response.statusCode());
        return JSON.readTree(response.body()).get("result");
    }

    private void assertTimesOut(String code) throws Exception {
        JsonNode result = result(code, 500L);
        assertFalse(result.get("success").asBoolean());
        assertEquals("Timed out after 0.5 s", result.get("exception").get("message").asText());
    }

    @Test
    public void aRunningScriptDoesNotHoldUpOtherRequests() throws Exception {
        CompletableFuture<HttpResponse<String>> script = execute("sleep(4000)", null);
        Thread.sleep(1000); // let it start

        HttpResponse<String> other = client.sendAsync(request("/other").build(), HttpResponse.BodyHandlers.ofString())
                .get(10, TimeUnit.SECONDS);

        assertEquals("done", other.body());
        assertFalse("the other request waited for the script", script.isDone());
    }

    @Test
    public void aScriptThatFinishesInTimeGivesItsResult() throws Exception {
        JsonNode result = result("[1, 2].map(x => x * 2).join()", 10_000L);

        assertTrue(result.toString(), result.get("success").asBoolean());
        assertEquals("2,4", result.get("output").asText());
    }

    @Test
    public void aScriptWithATimeoutGivesTheSameNumbersAsOneWithout() throws Exception {
        assertEquals("2", result("4 / 2", null).get("output").asText());
        assertEquals("2", result("4 / 2", 10_000L).get("output").asText());
    }

    @Test
    public void aScriptWithATimeoutCannotUseJavaClassesEither() throws Exception {
        for (Long timeoutMs : new Long[]{null, 10_000L}) {
            JsonNode result = result("ChatMessageType.TEXT.getClass()", timeoutMs);

            assertFalse(result.get("success").asBoolean());
            assertTrue(result.toString(), result.get("exception").get("message").asText()
                    .startsWith("Java class \"java.lang.Class\" is not available to scripts."));
        }
    }

    @Test
    public void aSleepingScriptTimesOut() throws Exception {
        assertTimesOut("sleep(600000)");
    }

    @Test
    public void aBusyScriptTimesOut() throws Exception {
        assertTimesOut("while (true) {}");
    }

    @Test
    public void aScriptCannotCatchItsTimeout() throws Exception {
        assertTimesOut("while (true) { try { sleep(5) } catch (e) {} }");
    }

    @Test
    public void aTimedOutScriptKeepsWhatItPrinted() throws Exception {
        // Long enough to start the script engine first, even on a busy machine.
        JsonNode result = result("print('before'); while (true) {}", 4000L);

        assertTrue(result.toString(), result.get("stdout").asText().contains("before"));
    }

    @Test
    public void aTimeoutMustBePositive() throws Exception {
        assertEquals(400, execute("1", 0L).get(10, TimeUnit.SECONDS).statusCode());
    }
}
