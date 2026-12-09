package net.akaritakai.stream.script;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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

/** Scripts' fetch(), against a local server. */
@Category(UnitTests.class)
public class ScriptFetchTest {
    private HttpServer server;
    private String origin;
    /** "METHOD path" of every request the server received. */
    private final List<String> received = new CopyOnWriteArrayList<>();
    /** Cookie and Host headers of the last request. */
    private volatile String lastCookie;
    private volatile String lastHost;

    private record Run(TaskResult result, List<String> lines) {
    }

    @Before
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        origin = "http://localhost:" + server.getAddress().getPort();
    }

    @After
    public void stopServer() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        received.add(exchange.getRequestMethod() + " " + path);
        lastCookie = exchange.getRequestHeaders().getFirst("Cookie");
        lastHost = exchange.getRequestHeaders().getFirst("Host");
        try {
            if (path.equals("/hello")) {
                exchange.getResponseHeaders().add("X-Test", "yes");
                send(exchange, 200, "hello");
            } else if (path.equals("/echo")) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                send(exchange, 201, exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("X-Thing")
                        + " " + body);
            } else if (path.equals("/json")) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                send(exchange, 200, "{\"a\": [1, 2], \"b\": \"two\"}");
            } else if (path.startsWith("/hop/")) {
                // /hop/N redirects N more times, then answers "landed".
                int n = Integer.parseInt(path.substring(5));
                if (n == 0) {
                    send(exchange, 200, "landed");
                } else {
                    redirect(exchange, 302, "/hop/" + (n - 1));
                }
            } else if (path.equals("/away")) {
                redirect(exchange, 302, "http://127.0.0.1:" + server.getAddress().getPort() + "/hello");
            } else if (path.equals("/see-other")) {
                exchange.getRequestBody().readAllBytes();
                redirect(exchange, 303, "/echo");
            } else if (path.equals("/slow")) {
                Thread.sleep(2000);
                send(exchange, 200, "late");
            } else if (path.equals("/big")) {
                send(exchange, 200, "x".repeat(100));
            } else if (path.startsWith("/v1/") || path.startsWith("/v2/")) {
                send(exchange, 200, "api " + path);
            } else {
                send(exchange, 404, "not here");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void redirect(HttpExchange exchange, int status, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(status, -1);
    }

    private ScriptFetchConfig.ScriptFetchConfigBuilder allowing(String... sites) {
        return ScriptFetchConfig.builder().allowlist(List.of(sites));
    }

    /** Runs code; its log lines are "LEVEL message", in order. */
    private Run run(ScriptFetchConfig config, String code) {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>(), config);
        String name = "fetch-" + UUID.randomUUID();
        Logger logger = (Logger) LoggerFactory.getLogger("net.akaritakai.stream.script.test." + name);
        logger.setLevel(Level.TRACE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            TaskResult result = manager.executeTask(
                    TaskEntry.builder().name(name).group("test").code(code).build(), Map.of());
            assertTrue("script failed: " + result.getException(), result.isSuccess());
            return new Run(result, appender.list.stream()
                    .map(e -> e.getLevel() + " " + e.getFormattedMessage().replaceFirst("^\\[\\d+] ", ""))
                    .collect(Collectors.toList()));
        } finally {
            logger.detachAppender(appender);
        }
    }

    /** What the script logged with console.log, without fetch's own log lines. */
    private List<String> printed(ScriptFetchConfig config, String code) {
        return run(config, code).lines().stream()
                .filter(line -> !line.matches("(INFO|WARN) fetch .*"))
                .collect(Collectors.toList());
    }

    /** Fetches url with init and logs "status statusText ok redirected url | body", or the rejection. */
    private static String fetchAndLog(String url, String init) {
        return "fetch('" + url + "'" + (init == null ? "" : ", " + init) + ").then(function (r) {"
                + "  return r.text().then(function (t) {"
                + "    console.log(r.status + ' ' + r.statusText + ' ' + r.ok + ' ' + r.redirected + ' ' + r.url + ' | ' + t);"
                + "  });"
                + "}).catch(function (e) { console.log('rejected ' + e.name + ': ' + e.message); });";
    }

    @Test
    public void getReturnsStatusHeadersAndText() {
        List<String> lines = printed(allowing(origin).build(), "fetch('" + origin + "/hello').then(function (r) {"
                + "  console.log(r.ok + ' ' + r.status + ' ' + r.statusText + ' ' + r.headers.get('x-test')"
                + "      + ' ' + r.headers.get('X-Missing') + ' ' + r.url + ' ' + r.redirected);"
                + "  return r.text();"
                + "}).then(function (t) { console.log(typeof t + ' ' + t); });");
        assertEquals(List.of("INFO true 200 OK yes null " + origin + "/hello false", "INFO string hello"), lines);
    }

    @Test
    public void postSendsMethodHeadersAndBodyButNotCookiesOrHost() {
        List<String> lines = printed(allowing(origin).build(), fetchAndLog(origin + "/echo",
                "{method: 'POST', headers: {'X-Thing': 'thing', Cookie: 'a=b', Host: 'evil.example'}, body: 'payload'}"));
        assertEquals(List.of("INFO 201 Created true false " + origin + "/echo | POST thing payload"), lines);
        assertNull(lastCookie);
        assertEquals(origin.substring("http://".length()), lastHost);
    }

    @Test
    public void jsonParsesTheBody() {
        List<String> lines = printed(allowing(origin).build(), "fetch('" + origin + "/json')"
                + ".then(function (r) { return r.json(); })"
                + ".then(function (j) { console.log(j.a.length + ' ' + j.a[1] + ' ' + j.b); });");
        assertEquals(List.of("INFO 2 2 two"), lines);
    }

    @Test
    public void bodyCanOnlyBeReadOnce() {
        List<String> lines = printed(allowing(origin).build(), "fetch('" + origin + "/hello').then(function (r) {"
                + "  return r.text().then(function () { return r.text(); });"
                + "}).catch(function (e) { console.log(e.name); });");
        assertEquals(List.of("INFO TypeError"), lines);
    }

    @Test
    public void unlistedSitesGet401WithoutARequest() {
        String other = "http://127.0.0.1:" + server.getAddress().getPort();
        Run run = run(allowing(origin).build(), fetchAndLog(other + "/hello", null));
        assertTrue(run.lines().toString(), run.lines().contains(
                "INFO 401 Unauthorized false false " + other + "/hello | Unauthorized"));
        assertTrue(run.lines().toString(), run.lines().stream()
                .anyMatch(l -> l.startsWith("WARN fetch GET " + other + "/hello refused")));
        assertEquals(List.of(), received);
    }

    @Test
    public void noConfigAllowsNothing() {
        List<String> lines = printed(ScriptFetchConfig.NONE, fetchAndLog(origin + "/hello", null));
        assertEquals(List.of("INFO 401 Unauthorized false false " + origin + "/hello | Unauthorized"), lines);
        assertEquals(List.of(), received);
    }

    @Test
    public void pathPrefixesAreEnforced() {
        ScriptFetchConfig config = allowing(origin + "/v1/").build();
        assertEquals(List.of("INFO 200 OK true false " + origin + "/v1/a | api /v1/a"),
                printed(config, fetchAndLog(origin + "/v1/a", null)));
        assertEquals(List.of("INFO 401 Unauthorized false false " + origin + "/v2/a | Unauthorized"),
                printed(config, fetchAndLog(origin + "/v2/a", null)));
        assertEquals(List.of("INFO 401 Unauthorized false false " + origin + "/v1/../v2/a | Unauthorized"),
                printed(config, fetchAndLog(origin + "/v1/../v2/a", null)));
        assertEquals(List.of("INFO 401 Unauthorized false false " + origin + "/v1/%2e%2e/v2/a | Unauthorized"),
                printed(config, fetchAndLog(origin + "/v1/%2e%2e/v2/a", null)));
        assertEquals(List.of("GET /v1/a"), received);
    }

    @Test
    public void redirectsToListedSitesAreFollowed() {
        assertEquals(List.of("INFO 200 OK true true " + origin + "/hop/0 | landed"),
                printed(allowing(origin).build(), fetchAndLog(origin + "/hop/3", null)));
    }

    @Test
    public void redirectsToUnlistedSitesGet401() {
        String other = "http://127.0.0.1:" + server.getAddress().getPort();
        assertEquals(List.of("INFO 401 Unauthorized false true " + other + "/hello | Unauthorized"),
                printed(allowing(origin).build(), fetchAndLog(origin + "/away", null)));
        assertEquals(List.of("GET /away"), received);
    }

    @Test
    public void seeOtherTurnsAPostIntoAGet() {
        assertEquals(List.of("INFO 201 Created true true " + origin + "/echo | GET null "),
                printed(allowing(origin).build(), fetchAndLog(origin + "/see-other", "{method: 'POST', body: 'x'}")));
    }

    @Test
    public void atMostFiveRedirectsByDefault() {
        ScriptFetchConfig config = allowing(origin).build();
        assertEquals(List.of("INFO 200 OK true true " + origin + "/hop/0 | landed"),
                printed(config, fetchAndLog(origin + "/hop/5", null)));
        List<String> lines = printed(config, fetchAndLog(origin + "/hop/6", null));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("INFO rejected TypeError: ")
                && lines.get(0).contains("too many redirects"));
    }

    @Test
    public void theRedirectLimitIsConfigurable() {
        ScriptFetchConfig config = allowing(origin).maxRedirects(1).build();
        assertEquals(List.of("INFO 200 OK true true " + origin + "/hop/0 | landed"),
                printed(config, fetchAndLog(origin + "/hop/1", null)));
        assertTrue(printed(config, fetchAndLog(origin + "/hop/2", null)).get(0).contains("too many redirects"));
    }

    @Test
    public void slowResponsesTimeOut() {
        List<String> lines = printed(allowing(origin).timeoutMs(300).build(), fetchAndLog(origin + "/slow", null));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("INFO rejected TypeError: ") && lines.get(0).contains("timed out"));
    }

    @Test
    public void largeResponsesAreRejected() {
        List<String> lines = printed(allowing(origin).maxResponseBytes(10).build(), fetchAndLog(origin + "/big", null));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("INFO rejected TypeError: ") && lines.get(0).contains("10 bytes"));
    }

    @Test
    public void connectionFailuresReject() throws IOException {
        int closed;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = socket.getLocalPort();
        }
        String site = "http://localhost:" + closed;
        List<String> lines = printed(allowing(site).build(), fetchAndLog(site + "/x", null));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("INFO rejected TypeError: "));
    }

    @Test
    public void aBodyWithGetIsRejected() {
        List<String> lines = printed(allowing(origin).build(), fetchAndLog(origin + "/hello", "{body: 'x'}"));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("INFO rejected TypeError: "));
        assertEquals(List.of(), received);
    }

    @Test
    public void eachFetchIsLogged() {
        Run run = run(allowing(origin).build(), "fetch('" + origin + "/hello')");
        assertTrue(run.lines().toString(), run.lines().stream()
                .anyMatch(l -> l.matches("INFO fetch GET " + origin + "/hello -> 200 \\(\\d+ ms\\)")));
    }
}
