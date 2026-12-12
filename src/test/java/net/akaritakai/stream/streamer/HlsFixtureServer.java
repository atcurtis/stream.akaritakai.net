package net.akaritakai.stream.streamer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Serves one HLS stream at {@code /media/master.m3u8}: two variants, each with {@link #SEGMENTS} ten-second
 * segments. Records every path requested.
 */
final class HlsFixtureServer implements AutoCloseable {
    static final int SEGMENTS = 6;

    private final Set<String> requested = ConcurrentHashMap.newKeySet();
    private final HttpServer server;

    HlsFixtureServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String masterUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/media/master.m3u8";
    }

    Set<String> requested() {
        return Set.copyOf(requested);
    }

    Set<String> segmentsRequested() {
        return requested.stream().filter(p -> p.endsWith(".ts")).collect(Collectors.toSet());
    }

    /** Waits until all of {@code expected} were requested, then a little longer, and returns the segments requested. */
    Set<String> awaitSegments(Set<String> expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!segmentsRequested().containsAll(expected) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        Thread.sleep(300);
        return segmentsRequested();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requested.add(path);
        String body;
        if (path.equals("/media/master.m3u8")) {
            body = "#EXTM3U\n"
                    + "#EXT-X-STREAM-INF:BANDWIDTH=1000000\nv0/index.m3u8\n"
                    + "#EXT-X-STREAM-INF:BANDWIDTH=2000000\nv1/index.m3u8\n";
        } else if (path.matches("/media/v[01]/index\\.m3u8")) {
            body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXT-X-PLAYLIST-TYPE:VOD\n"
                    + IntStream.range(0, SEGMENTS).mapToObj(i -> "#EXTINF:10.0,\nseg" + i + ".ts\n")
                    .collect(Collectors.joining())
                    + "#EXT-X-ENDLIST\n";
        } else if (path.matches("/media/v[01]/seg\\d\\.ts")) {
            body = "segment";
        } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
