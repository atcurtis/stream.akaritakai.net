package net.akaritakai.stream.admin;

import com.sun.net.httpserver.HttpServer;
import io.vertx.core.json.JsonObject;
import net.akaritakai.stream.Main;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.Options;
import net.akaritakai.stream.debug.TouchTimer;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Stack;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.*;

/** The commands that control a running server, such as "chat setemoji". */
@Category(UnitTests.class)
public class AdminCommandsTest {

    /** Main finds STREAM_START as Stream.start(), and HEALTH as Health.run(). */
    @Test
    public void everyCommandIsImplemented() {
        List<String> missing = new ArrayList<>();
        for (Main.Command command : Main.Command.values()) {
            if (command == Main.Command.RUN) {
                continue; // runs the server itself
            }
            String[] name = command.name().split("_", 2);
            try {
                Class.forName(getClass().getPackageName() + "." + name[0].charAt(0)
                                + name[0].substring(1).toLowerCase(Locale.US))
                        .getMethod(name.length == 1 ? "run" : name[1].toLowerCase(Locale.US));
            } catch (ReflectiveOperationException e) {
                missing.add(command.name());
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    public void setemojiSavesTheEmoji() throws Exception {
        assertEquals(":wave:", setemoji(":wave:"));
    }

    /** Runs the command against a stand-in server; the emoji name it was sent. */
    private static String setemoji(String name) throws Exception {
        CompletableFuture<String> request = new CompletableFuture<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            request.complete(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + new String(exchange.getRequestBody().readAllBytes()));
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("OK".getBytes());
            exchange.close();
        });
        server.start();
        try {
            Options opt = new Options();
            opt.host = server.getAddress().getAddress().getHostAddress();
            opt.port = server.getAddress().getPort();
            opt.apiKey = "test-key";
            opt.nickname = name;
            opt.emoji = "https://example.com/wave.png";
            new Chat(new TouchTimer(), opt, new CompletableFuture<>(), new Stack<>()).setemoji();
        } finally {
            server.stop(0);
        }
        String[] parts = request.getNow("").split(" ", 3);
        assertEquals("POST /chat/emoji", parts[0] + " " + parts[1]);
        JsonObject body = new JsonObject(parts[2]);
        assertEquals("test-key", body.getString("key"));
        assertEquals("https://example.com/wave.png", body.getJsonObject("emoji").getString("url"));
        return body.getJsonObject("emoji").getString("name");
    }
}
