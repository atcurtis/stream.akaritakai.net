package net.akaritakai.stream.script;

import net.akaritakai.stream.config.ScriptFetchConfig;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes scripts' HTTP requests, bound as {@code fetch} until fetch.js replaces it with the standard
 * {@code fetch()} API. Only sites on the {@code scriptFetch.allowlist} are fetched; others, including
 * redirects to them, get a 401 response without a request being sent. This guards against mistakes, not
 * hostile scripts: scripts can still reach Java directly, so they must be trusted.
 */
public final class ScriptFetch {
    /** Headers scripts may not set: the client sets them, or they would carry cookies. */
    private static final Set<String> DROPPED_HEADERS = Set.of(
            "host", "cookie", "cookie2", "connection", "content-length", "expect", "upgrade", "keep-alive",
            "transfer-encoding", "te", "trailer", "proxy-connection");
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    /** An allowlist entry whose host starts with "*.": the scheme part, and the rest after the "*.". */
    private static final Pattern WILDCARD_HOST = Pattern.compile("(?i)^(https?://)\\*\\.(.+)$");
    private static final Pattern CHARSET = Pattern.compile("(?i);\\s*charset=\"?([^\";\\s]+)");
    private static final Map<Integer, String> STATUS_TEXT = Map.ofEntries(
            Map.entry(200, "OK"), Map.entry(201, "Created"), Map.entry(202, "Accepted"),
            Map.entry(204, "No Content"), Map.entry(206, "Partial Content"),
            Map.entry(301, "Moved Permanently"), Map.entry(302, "Found"), Map.entry(303, "See Other"),
            Map.entry(304, "Not Modified"), Map.entry(307, "Temporary Redirect"), Map.entry(308, "Permanent Redirect"),
            Map.entry(400, "Bad Request"), Map.entry(401, "Unauthorized"), Map.entry(403, "Forbidden"),
            Map.entry(404, "Not Found"), Map.entry(405, "Method Not Allowed"), Map.entry(409, "Conflict"),
            Map.entry(410, "Gone"), Map.entry(413, "Content Too Large"), Map.entry(415, "Unsupported Media Type"),
            Map.entry(422, "Unprocessable Content"), Map.entry(429, "Too Many Requests"),
            Map.entry(500, "Internal Server Error"), Map.entry(501, "Not Implemented"),
            Map.entry(502, "Bad Gateway"), Map.entry(503, "Service Unavailable"), Map.entry(504, "Gateway Timeout"));

    /**
     * One allowlist entry: an origin, and a path prefix ("" for the whole site). With {@code anySubdomain}, the
     * entry was {@code *.host}: it matches every subdomain of host, at any depth, but not host itself.
     */
    record Site(String scheme, String host, boolean anySubdomain, int port, String pathPrefix) {
        boolean allows(URI uri, String path) {
            String uriHost = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean hostMatches = anySubdomain ? uriHost.endsWith("." + host) : host.equals(uriHost);
            if (!scheme.equals(uri.getScheme().toLowerCase(Locale.ROOT)) || !hostMatches
                    || port != ScriptFetch.port(uri)) {
                return false;
            }
            return pathPrefix.isEmpty() || path.equals(pathPrefix) || path.startsWith(pathPrefix + "/");
        }
    }

    /** What a fetch produced: a response, or an error that fetch.js turns into a rejected TypeError. */
    public static final class Result {
        private final int status;
        private final String url;
        private final boolean redirected;
        private final Map<String, List<String>> headers;
        private final String body;
        private final String error;

        private Result(int status, String url, boolean redirected, Map<String, List<String>> headers, String body,
                       String error) {
            this.status = status;
            this.url = url;
            this.redirected = redirected;
            this.headers = headers;
            this.body = body;
            this.error = error;
        }

        static Result failed(String error) {
            return new Result(0, null, false, Map.of(), null, error);
        }

        static Result unauthorized(String url, boolean redirected) {
            return new Result(401, url, redirected, Map.of("content-type", List.of("text/plain;charset=UTF-8")),
                    "Unauthorized", null);
        }

        public int status() {
            return status;
        }

        public String statusText() {
            return STATUS_TEXT.getOrDefault(status, "");
        }

        public String url() {
            return url;
        }

        public boolean redirected() {
            return redirected;
        }

        /** The named header's values joined by ", ", or null; names are case-insensitive. */
        public String header(String name) {
            List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
            return values == null || values.isEmpty() ? null : String.join(", ", values);
        }

        public String body() {
            return body;
        }

        public String error() {
            return error;
        }
    }

    private final ScriptFetchConfig config;
    private final List<Site> sites;
    private final HttpClient client;
    private final Logger log;

    ScriptFetch(ScriptFetchConfig config, List<Site> sites, HttpClient client, Logger log) {
        this.config = config;
        this.sites = sites;
        this.client = client;
        this.log = log;
    }

    /** A client that follows no redirects itself and keeps no cookies. */
    static HttpClient newClient(ScriptFetchConfig config) {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(config.getConnectTimeoutMs()))
                .build();
    }

    /**
     * The allowlist's entries; ones that aren't an http(s) origin with an optional path are skipped. The host may
     * start with "*." to allow any subdomain of the rest, which must have at least two labels ("*.com" is skipped).
     */
    static List<Site> parseAllowlist(List<String> allowlist, Logger log) {
        List<Site> sites = new ArrayList<>();
        for (String entry : Optional.ofNullable(allowlist).orElse(List.of())) {
            try {
                Matcher wildcard = WILDCARD_HOST.matcher(entry.trim());
                boolean anySubdomain = wildcard.matches();
                String parsed = anySubdomain ? wildcard.group(1) + wildcard.group(2) : entry.trim();
                if (parsed.contains("*")) {
                    throw new URISyntaxException(entry, "only a leading \"*.\" in the host may be a wildcard");
                }
                URI uri = new URI(parsed);
                String path = Optional.ofNullable(uri.getPath()).orElse("");
                if (!isHttp(uri) || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                        || uri.getRawFragment() != null || hasDotSegment(path)) {
                    throw new URISyntaxException(entry, "not an http(s) origin with an optional path");
                }
                String host = uri.getHost().toLowerCase(Locale.ROOT);
                if (anySubdomain && !host.contains(".")) {
                    throw new URISyntaxException(entry, "\"*.\" must be followed by at least two labels");
                }
                sites.add(new Site(uri.getScheme().toLowerCase(Locale.ROOT), host, anySubdomain,
                        port(uri), path.replaceAll("/+$", "")));
            } catch (URISyntaxException e) {
                log.warn("Ignoring scriptFetch.allowlist entry {}: {}", entry, e.getMessage());
            }
        }
        return List.copyOf(sites);
    }

    private static boolean isHttp(URI uri) {
        String scheme = uri.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    private static int port(URI uri) {
        return uri.getPort() != -1 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    /** "." or ".." segments, after percent-decoding, so "/v1/%2e%2e/admin" can't escape a path prefix. */
    private static boolean hasDotSegment(String decodedPath) {
        for (String segment : decodedPath.split("/", -1)) {
            if (segment.equals(".") || segment.equals("..")) {
                return true;
            }
        }
        return false;
    }

    private boolean allowed(URI uri) {
        String path = Optional.ofNullable(uri.getPath()).orElse("");
        if (uri.getRawUserInfo() != null || hasDotSegment(path)) {
            return false;
        }
        String normalized = path.isEmpty() ? "/" : path;
        return sites.stream().anyMatch(site -> site.allows(uri, normalized));
    }

    /**
     * Fetches url; called by fetch.js. headers holds names and values alternately. Never throws: failures come
     * back as {@link Result#error()}.
     */
    public Result fetch(String url, String method, String[] headers, String body) {
        long started = System.nanoTime();
        long deadline = started + TimeUnit.MILLISECONDS.toNanos(config.getTimeoutMs());
        URI uri;
        try {
            uri = new URI(url);
            if (!isHttp(uri) || uri.getHost() == null) {
                return Result.failed("fetch failed: " + url + " is not an absolute http(s) URL");
            }
        } catch (URISyntaxException e) {
            return Result.failed("fetch failed: invalid URL " + url);
        }
        method = method.toUpperCase(Locale.ROOT);
        if (body != null && (method.equals("GET") || method.equals("HEAD"))) {
            return Result.failed("fetch failed: a " + method + " request cannot have a body");
        }
        boolean redirected = false;
        for (int redirects = 0; ; redirects++) {
            if (!allowed(uri)) {
                log.warn("fetch {} {} refused: not on scriptFetch.allowlist", method, uri);
                return Result.unauthorized(uri.toString(), redirected);
            }
            HttpResponse<byte[]> response;
            try {
                response = send(uri, method, headers, body, deadline);
            } catch (FetchException e) {
                log.warn("fetch {} {} failed: {}", method, uri, e.getMessage());
                return Result.failed("fetch failed: " + e.getMessage());
            }
            int status = response.statusCode();
            Optional<String> location = response.headers().firstValue("location");
            if (!REDIRECTS.contains(status) || location.isEmpty()) {
                log.info("fetch {} {} -> {} ({} ms)", method, uri, status,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                return new Result(status, uri.toString(), redirected, lowerCaseNames(response.headers().map()),
                        decode(response), null);
            }
            if (redirects >= config.getMaxRedirects()) {
                log.warn("fetch {} {} failed: too many redirects", method, url);
                return Result.failed("fetch failed: too many redirects (more than " + config.getMaxRedirects() + ")");
            }
            try {
                uri = uri.resolve(new URI(location.get()));
            } catch (URISyntaxException | IllegalArgumentException e) {
                return Result.failed("fetch failed: invalid redirect location " + location.get());
            }
            if (status == 303 || ((status == 301 || status == 302) && method.equals("POST"))) {
                // As browsers do: the redirected request is a GET without the body.
                method = method.equals("HEAD") ? "HEAD" : "GET";
                body = null;
            }
            redirected = true;
        }
    }

    private static final class FetchException extends Exception {
        FetchException(String message) {
            super(message);
        }
    }

    private HttpResponse<byte[]> send(URI uri, String method, String[] headers, String body, long deadline)
            throws FetchException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            throw new FetchException("timed out after " + config.getTimeoutMs() + " ms");
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofNanos(remaining))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (headers != null) {
            for (int i = 0; i + 1 < headers.length; i += 2) {
                if (!DROPPED_HEADERS.contains(headers[i].toLowerCase(Locale.ROOT))) {
                    try {
                        request.header(headers[i], headers[i + 1]);
                    } catch (IllegalArgumentException e) {
                        throw new FetchException("invalid header " + headers[i]);
                    }
                }
            }
        }
        CompletableFuture<HttpResponse<byte[]>> future =
                client.sendAsync(request.build(), info -> new LimitedBody(config.getMaxResponseBytes()));
        try {
            return future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new FetchException("timed out after " + config.getTimeoutMs() + " ms");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new FetchException("interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof java.net.http.HttpTimeoutException) {
                throw new FetchException("timed out after " + config.getTimeoutMs() + " ms");
            }
            String message = cause.getMessage();
            throw new FetchException(message == null || message.isBlank() ? cause.getClass().getSimpleName() : message);
        }
    }

    private static Map<String, List<String>> lowerCaseNames(Map<String, List<String>> headers) {
        Map<String, List<String>> result = new java.util.HashMap<>();
        headers.forEach((name, values) -> result.merge(name.toLowerCase(Locale.ROOT), values, (a, b) -> {
            List<String> merged = new ArrayList<>(a);
            merged.addAll(b);
            return merged;
        }));
        return result;
    }

    /** The body as text, in the Content-Type's charset, else UTF-8. */
    private static String decode(HttpResponse<byte[]> response) {
        Charset charset = StandardCharsets.UTF_8;
        Optional<String> type = response.headers().firstValue("content-type");
        if (type.isPresent()) {
            Matcher m = CHARSET.matcher(type.get());
            if (m.find()) {
                try {
                    charset = Charset.forName(m.group(1));
                } catch (IllegalArgumentException e) {
                    // Unknown charset: keep UTF-8.
                }
            }
        }
        return new String(response.body(), charset);
    }

    /** Collects the body, failing once it passes the size limit instead of holding all of it. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final long limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        LimitedBody(long limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) {
                return;
            }
            for (ByteBuffer buffer : buffers) {
                if (bytes.size() + (long) buffer.remaining() > limit) {
                    subscription.cancel();
                    result.completeExceptionally(new java.io.IOException(
                            "response is larger than the limit of " + limit + " bytes"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            result.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            result.complete(bytes.toByteArray());
        }
    }
}
