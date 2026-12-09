package net.akaritakai.stream.script;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ScriptFetchConfig;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

import javax.script.ScriptEngineManager;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/** Scripts' discord.post, against a local server standing in for a Discord webhook. */
@Category(UnitTests.class)
public class ScriptDiscordTest {
    /** The secret part of the stand-in webhook URL: it must never be logged or put in an error. */
    private static final String SECRET = "s3cr3t-webhook-token";

    private HttpServer server;
    private String base;
    /** Bodies of the requests the server received, with "METHOD content-type " in front. */
    private final List<String> received = new CopyOnWriteArrayList<>();

    private record Run(TaskResult result, List<String> lines) {
        /** The failure's message, and its causes', for checking what a failed script reports. */
        String failure() {
            assertFalse("script should have failed", result.isSuccess());
            StringBuilder messages = new StringBuilder();
            for (var e = result.getException(); e != null; e = e.getCause()) {
                messages.append(e.getMessage()).append(" | ");
            }
            return messages.toString();
        }
    }

    @Before
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://localhost:" + server.getAddress().getPort();
    }

    @After
    public void stopServer() {
        server.stop(0);
    }

    /** Webhooks are /api/webhooks/{id}/{token}; the id says how the stand-in answers. */
    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Content-Type")
                + " " + body);
        String id = exchange.getRequestURI().getPath().split("/")[3];
        switch (id) {
            case "1" -> send(exchange, 204, null);
            case "2" -> send(exchange, 400, "{\"message\": \"Cannot send an empty message\", \"code\": 50006}");
            case "3" -> {
                // Rate-limited once, then accepted.
                if (received.size() == 1) {
                    send(exchange, 429, "{\"message\": \"You are being rate limited.\", \"retry_after\": 0.2, \"global\": false}");
                } else {
                    send(exchange, 204, null);
                }
            }
            case "4" -> send(exchange, 429, "{\"message\": \"You are being rate limited.\", \"retry_after\": 0.05, \"global\": false}");
            case "5" -> send(exchange, 429, "{\"message\": \"You are being rate limited.\", \"retry_after\": 60, \"global\": false}");
            case "6" -> send(exchange, 502, "<html>bad gateway " + SECRET + "</html>");
            default -> send(exchange, 404, "{\"message\": \"Unknown Webhook\", \"code\": 10015}");
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        if (body == null) {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private String webhook(int id) {
        return base + "/api/webhooks/" + id + "/" + SECRET;
    }

    /** Runs code with the given webhook URL; its log lines are "LEVEL message", in order. */
    private static Run run(String webhookUrl, String code) {
        ScriptManager manager = new ScriptManager(new ScriptEngineManager().getEngineByMimeType("application/javascript"),
                new HashMap<>(), ScriptFetchConfig.NONE, webhookUrl);
        String name = "discord-" + UUID.randomUUID();
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TaskResult result = manager.executeTask(
                    TaskEntry.builder().name(name).group("test").code(code).build(), Map.of());
            return new Run(result, appender.list.stream()
                    .map(e -> e.getLevel() + " " + e.getFormattedMessage().replaceFirst("^\\[\\d+] ", ""))
                    .collect(Collectors.toList()));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static void assertNoSecret(Run run) {
        for (String line : run.lines()) {
            assertFalse("logged the webhook secret: " + line, line.contains(SECRET));
        }
        assertFalse("output has the webhook secret", String.valueOf(run.result().getStdout()).contains(SECRET));
        assertFalse("error has the webhook secret", String.valueOf(run.result().getException()).contains(SECRET));
    }

    @Test
    public void postSendsTheContentAsJsonAndReturnsTrue() throws IOException {
        Run run = run(webhook(1), "console.log(discord.post('@here Now Playing: \"Café\"'))");
        assertTrue("script failed: " + run.result().getException(), run.result().isSuccess());
        assertTrue(run.lines().toString(), run.lines().contains("INFO true"));
        assertEquals(1, received.size());
        String request = received.get(0);
        assertTrue(request, request.startsWith("POST application/json "));
        JsonNode json = new ObjectMapper().readTree(request.substring("POST application/json ".length()));
        // Only the content: mentions are left to Discord's defaults, so @here pings as it did from Python.
        assertEquals(List.of("content"), List.copyOf(iterable(json.fieldNames())));
        assertEquals("@here Now Playing: \"Café\"", json.get("content").asText());
        assertNoSecret(run);
    }

    @Test
    public void successIsLoggedWithTheWebhookIdOnly() {
        Run run = run(webhook(1), "discord.post('hello')");
        assertTrue(run.lines().toString(), run.lines().stream()
                .anyMatch(line -> line.startsWith("INFO discord.post: ") && line.contains("webhook 1")));
        assertNoSecret(run);
    }

    @Test
    public void rejectionFailsTheScriptWithDiscordsStatusAndMessage() {
        Run run = run(webhook(2), "discord.post('x')");
        String failure = run.failure();
        assertTrue(failure, failure.contains("400"));
        assertTrue(failure, failure.contains("Cannot send an empty message"));
        assertNoSecret(run);
    }

    @Test
    public void scriptsCanCatchARejection() {
        Run run = run(webhook(2), "try { discord.post('x'); console.log('posted'); }"
                + " catch (e) { console.log('caught'); }");
        assertTrue("script failed: " + run.result().getException(), run.result().isSuccess());
        assertTrue(run.lines().toString(), run.lines().contains("INFO caught"));
    }

    @Test
    public void nonJsonErrorBodiesAreReportedWithoutTheSecret() {
        Run run = run(webhook(6), "discord.post('x')");
        String failure = run.failure();
        assertTrue(failure, failure.contains("502"));
        assertNoSecret(run);
    }

    @Test
    public void rateLimitIsWaitedOutAndRetriedOnce() {
        long start = System.nanoTime();
        Run run = run(webhook(3), "console.log(discord.post('x'))");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue("script failed: " + run.result().getException(), run.result().isSuccess());
        assertTrue(run.lines().toString(), run.lines().contains("INFO true"));
        assertEquals(2, received.size());
        assertTrue("retried after " + elapsedMs + " ms", elapsedMs >= 200);
    }

    @Test
    public void aSecondRateLimitFails() {
        Run run = run(webhook(4), "discord.post('x')");
        assertTrue(run.failure(), run.failure().contains("429"));
        assertEquals(2, received.size());
    }

    @Test
    public void aLongRateLimitFailsWithoutWaiting() {
        long start = System.nanoTime();
        Run run = run(webhook(5), "discord.post('x')");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(run.failure(), run.failure().contains("429"));
        assertEquals(1, received.size());
        assertTrue("waited " + elapsedMs + " ms", elapsedMs < 5_000);
    }

    @Test
    public void contentOverDiscordsLimitIsRefusedWithoutARequest() {
        Run run = run(webhook(1), "discord.post(new Array(2002).join('a'))");
        assertTrue(run.failure(), run.failure().contains("2000"));
        assertEquals(0, received.size());
    }

    @Test
    public void contentAtDiscordsLimitIsSent() {
        Run run = run(webhook(1), "console.log(discord.post(new Array(2001).join('a')))");
        assertTrue("script failed: " + run.result().getException(), run.result().isSuccess());
        assertEquals(1, received.size());
    }

    @Test
    public void emptyContentIsRefusedWithoutARequest() {
        assertFalse(run(webhook(1), "discord.post('')").result().isSuccess());
        assertFalse(run(webhook(1), "discord.post(null)").result().isSuccess());
        assertEquals(0, received.size());
    }

    @Test
    public void withoutAWebhookPostWarnsAndReturnsFalse() {
        Run run = run(null, "console.log(discord.post('hello'))");
        assertTrue("script failed: " + run.result().getException(), run.result().isSuccess());
        assertTrue(run.lines().toString(), run.lines().contains("INFO false"));
        assertTrue(run.lines().toString(), run.lines().stream()
                .anyMatch(line -> line.startsWith("WARN ") && line.contains("discordWebhookUrl")));
        assertEquals(0, received.size());
    }

    @Test
    public void anUnreachableWebhookFailsWithoutTheSecret() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        Run run = run("http://localhost:" + closedPort + "/api/webhooks/1/" + SECRET, "discord.post('x')");
        assertTrue(run.failure(), run.failure().contains("Discord"));
        assertNoSecret(run);
    }

    @Test
    public void anInvalidWebhookUrlFailsWithoutRepeatingIt() {
        Run run = run("https://discord.com/api/webhooks/1/" + SECRET + " oops", "discord.post('x')");
        assertTrue(run.failure(), run.failure().contains("discordWebhookUrl"));
        assertNoSecret(run);
    }

    private static <T> List<T> iterable(java.util.Iterator<T> it) {
        List<T> list = new java.util.ArrayList<>();
        it.forEachRemaining(list::add);
        return list;
    }
}
