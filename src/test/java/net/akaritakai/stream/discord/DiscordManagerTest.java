package net.akaritakai.stream.discord;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.akaritakai.stream.UnitTests;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

/** DiscordManager's posts, against a local server standing in for a Discord webhook. */
@Category(UnitTests.class)
public class DiscordManagerTest {
    /** The secret part of the stand-in webhook URL: it must never be logged or put in an error. */
    static final String SECRET = "s3cr3t-webhook-token";

    private HttpServer server;
    private String base;
    /** Requests the server received: "METHOD content-type body". */
    private final List<String> received = new CopyOnWriteArrayList<>();
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://localhost:" + server.getAddress().getPort();
        Logger logger = logger();
        logger.setLevel(Level.TRACE);
        appender.start();
        logger.addAppender(appender);
    }

    @After
    public void stop() {
        logger().detachAppender(appender);
        server.stop(0);
    }

    /**
     * DiscordManager's logback logger. While SLF4J is still starting, tests running in parallel get a
     * placeholder logger instead, so wait for the real one.
     */
    private static Logger logger() {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (true) {
            org.slf4j.Logger logger = LoggerFactory.getLogger(DiscordManager.class);
            if (logger instanceof Logger logback) {
                return logback;
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("SLF4J did not start: " + logger.getClass());
            }
            Thread.onSpinWait();
        }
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

    private List<String> logLines() {
        List<String> lines = new ArrayList<>();
        for (ILoggingEvent e : List.copyOf(appender.list)) {
            lines.add(e.getLevel() + " " + e.getFormattedMessage());
        }
        return lines;
    }

    private void assertNoSecretLogged() {
        for (String line : logLines()) {
            assertFalse("logged the webhook secret: " + line, line.contains(SECRET));
        }
    }

    /** Posts content to a manager for webhookUrl and returns the error it threw. */
    private RuntimeException failure(String webhookUrl, String content) {
        try {
            new DiscordManager(webhookUrl).post(content);
        } catch (RuntimeException e) {
            assertFalse("error has the webhook secret: " + e, String.valueOf(e.getMessage()).contains(SECRET));
            assertNoSecretLogged();
            return e;
        }
        throw new AssertionError("post should have failed");
    }

    @Test
    public void postSendsOnlyTheContentAsJsonAndReturnsTrue() throws IOException {
        assertTrue(new DiscordManager(webhook(1)).post("@here Now Playing: \"Café\""));
        assertEquals(1, received.size());
        String request = received.get(0);
        assertTrue(request, request.startsWith("POST application/json "));
        JsonNode json = new ObjectMapper().readTree(request.substring("POST application/json ".length()));
        // Only the content: mentions are left to Discord's defaults, so @here pings as it did from Python.
        List<String> fields = new ArrayList<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(List.of("content"), fields);
        assertEquals("@here Now Playing: \"Café\"", json.get("content").asText());
        assertNoSecretLogged();
    }

    @Test
    public void successIsLoggedWithTheWebhookIdOnly() {
        new DiscordManager(webhook(1)).post("hello");
        assertTrue(logLines().toString(), logLines().stream()
                .anyMatch(line -> line.startsWith("INFO ") && line.contains("webhook 1")));
        assertNoSecretLogged();
    }

    @Test
    public void isConfiguredOnlyWithAWebhook() {
        assertTrue(new DiscordManager(webhook(1)).isConfigured());
        assertFalse(new DiscordManager(null).isConfigured());
        assertFalse(new DiscordManager("  ").isConfigured());
    }

    @Test
    public void rejectionThrowsDiscordsStatusAndMessage() {
        String message = failure(webhook(2), "x").getMessage();
        assertTrue(message, message.contains("400"));
        assertTrue(message, message.contains("Cannot send an empty message"));
    }

    @Test
    public void nonJsonErrorBodiesAreReportedWithoutTheSecret() {
        String message = failure(webhook(6), "x").getMessage();
        assertTrue(message, message.contains("502"));
    }

    @Test
    public void rateLimitIsWaitedOutAndRetriedOnce() {
        long start = System.nanoTime();
        assertTrue(new DiscordManager(webhook(3)).post("x"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertEquals(2, received.size());
        assertTrue("retried after " + elapsedMs + " ms", elapsedMs >= 200);
    }

    @Test
    public void aSecondRateLimitFails() {
        String message = failure(webhook(4), "x").getMessage();
        assertTrue(message, message.contains("429"));
        assertEquals(2, received.size());
    }

    @Test
    public void aLongRateLimitFailsWithoutWaiting() {
        long start = System.nanoTime();
        String message = failure(webhook(5), "x").getMessage();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(message, message.contains("429"));
        assertEquals(1, received.size());
        assertTrue("waited " + elapsedMs + " ms", elapsedMs < 5_000);
    }

    @Test
    public void contentOverDiscordsLimitIsRefusedWithoutARequest() {
        String message = failure(webhook(1), "a".repeat(2001)).getMessage();
        assertTrue(message, message.contains("2000"));
        assertEquals(0, received.size());
    }

    @Test
    public void contentAtDiscordsLimitIsSent() {
        // Counted in characters, so an emoji (two UTF-16 units) counts once.
        assertTrue(new DiscordManager(webhook(1)).post("🎬".repeat(2000)));
        assertEquals(1, received.size());
    }

    @Test
    public void emptyContentIsRefusedWithoutARequest() {
        failure(webhook(1), "");
        failure(webhook(1), null);
        assertEquals(0, received.size());
    }

    @Test
    public void withoutAWebhookPostWarnsAndReturnsFalse() {
        assertFalse(new DiscordManager(null).post("hello"));
        assertTrue(logLines().toString(), logLines().stream()
                .anyMatch(line -> line.startsWith("WARN ") && line.contains("discordWebhookUrl")));
        assertEquals(0, received.size());
    }

    @Test
    public void anUnreachableWebhookFailsWithoutTheSecret() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        String message = failure("http://localhost:" + closedPort + "/api/webhooks/1/" + SECRET, "x").getMessage();
        assertTrue(message, message.contains("Discord"));
    }

    @Test
    public void anInvalidWebhookUrlFailsWithoutRepeatingIt() {
        String message = failure("https://discord.com/api/webhooks/1/" + SECRET + " oops", "x").getMessage();
        assertTrue(message, message.contains("discordWebhookUrl"));
    }
}
