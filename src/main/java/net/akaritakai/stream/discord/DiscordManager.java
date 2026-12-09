package net.akaritakai.stream.discord;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Posts messages to Discord through the webhook in the config's {@code discordWebhookUrl}. Registered as an
 * MBean under {@code GlobalNames.discordManagerName}, so scripts reach it as {@code discord}, as they do chat.
 * A webhook URL carries its secret token, so neither the URL nor anything Discord sends back verbatim is
 * logged or put in an error: messages name the webhook by its numeric id only.
 */
public final class DiscordManager implements DiscordManagerMBean {
    private static final Logger LOG = LoggerFactory.getLogger(DiscordManager.class);
    /** Discord's limit on a message's content. */
    static final int MAX_CONTENT_LENGTH = 2000;
    /** The longest rate-limit wait honoured; Discord asking for longer fails the post instead. */
    static final long MAX_RETRY_WAIT_MS = 10_000;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Pattern WEBHOOK_ID = Pattern.compile("/webhooks/(\\d+)(?:/|$)");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String webhookUrl;
    private final HttpClient client;

    /** webhookUrl may be null or blank: posts are then only logged. */
    public DiscordManager(String webhookUrl) {
        this.webhookUrl = webhookUrl == null || webhookUrl.isBlank() ? null : webhookUrl.trim();
        this.client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public boolean isConfigured() {
        return webhookUrl != null;
    }

    @Override
    public boolean post(String content) {
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("discord.post needs a message to send");
        }
        int length = content.codePointCount(0, content.length());
        if (length > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("discord.post: the message is " + length
                    + " characters, over Discord's limit of " + MAX_CONTENT_LENGTH);
        }
        if (webhookUrl == null) {
            LOG.warn("discord.post: no discordWebhookUrl is configured, so this was not sent: {}", content);
            return false;
        }
        URI uri;
        try {
            uri = new URI(webhookUrl);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new URISyntaxException("", "no scheme or host");
            }
        } catch (URISyntaxException e) {
            throw new IllegalStateException("discord.post: discordWebhookUrl in the config is not a valid URL");
        }
        String webhook = "webhook " + webhookId(uri);
        String body;
        try {
            body = JSON.writeValueAsString(Map.of("content", content));
        } catch (IOException e) {
            throw new IllegalStateException("discord.post could not encode the message", e);
        }
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = send(request, webhook);
        if (response.statusCode() == 429) {
            long waitMs = retryAfterMs(response);
            if (waitMs > MAX_RETRY_WAIT_MS) {
                throw rejected(response, webhook, "asked to wait " + waitMs + " ms");
            }
            LOG.info("discord.post: {} is rate limited; retrying in {} ms", webhook, waitMs);
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("discord.post was interrupted while rate limited");
            }
            response = send(request, webhook);
        }
        if (response.statusCode() / 100 != 2) {
            throw rejected(response, webhook, null);
        }
        LOG.info("discord.post: sent {} characters to {}", length, webhook);
        return true;
    }

    private HttpResponse<String> send(HttpRequest request, String webhook) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("discord.post was interrupted");
        } catch (IOException e) {
            // Report only the kind of failure: an exception's message could carry the URL.
            throw new IllegalStateException("discord.post could not reach Discord (" + webhook + "): "
                    + e.getClass().getSimpleName());
        }
    }

    /** The id in /api/webhooks/{id}/{token}: safe to log, unlike the token. */
    static String webhookId(URI uri) {
        Matcher m = WEBHOOK_ID.matcher(String.valueOf(uri.getRawPath()));
        return m.find() ? m.group(1) : "(unknown id)";
    }

    /** Discord's retry_after (seconds, in the body or the Retry-After header) in milliseconds. */
    private static long retryAfterMs(HttpResponse<String> response) {
        JsonNode json = parse(response.body());
        double seconds = json != null && json.path("retry_after").isNumber()
                ? json.path("retry_after").asDouble()
                : response.headers().firstValue("Retry-After").map(DiscordManager::parseSeconds).orElse(1.0);
        return (long) Math.ceil(Math.max(0, seconds) * 1000);
    }

    private static double parseSeconds(String text) {
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }

    /** An error with Discord's status and, when it sent one as JSON, its message. */
    private IllegalStateException rejected(HttpResponse<String> response, String webhook, String detail) {
        StringBuilder message = new StringBuilder("Discord rejected the message (").append(webhook).append("): ")
                .append(response.statusCode());
        JsonNode json = parse(response.body());
        if (json != null && json.path("message").isTextual()) {
            message.append(' ').append(json.path("message").asText());
        }
        if (detail != null) {
            message.append(" (").append(detail).append(')');
        }
        String text = message.toString();
        // Discord's own message shouldn't hold the token, but make sure.
        if (webhookUrl != null) {
            text = text.replace(webhookUrl, "<discordWebhookUrl>");
        }
        return new IllegalStateException(text);
    }

    private static JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode node = JSON.readTree(body);
            return node != null && node.isObject() ? node : null;
        } catch (IOException e) {
            return null;
        }
    }
}
