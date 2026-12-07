package net.akaritakai.stream.handler;

import io.netty.handler.codec.DecoderResult;
import io.vertx.core.*;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.*;
import io.vertx.core.http.impl.HttpServerRequestInternal;
import io.vertx.core.impl.ConcurrentHashSet;
import io.vertx.core.impl.ContextInternal;
import io.vertx.core.net.HostAndPort;
import io.vertx.core.net.NetSocket;
import io.vertx.core.net.ProxyOptions;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.RoutingContext;
import io.vertx.httpproxy.HttpProxy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.security.cert.X509Certificate;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ReadAheadProxyHandler implements Handler<RoutingContext> {
    private static final Logger LOG = LoggerFactory.getLogger(ReadAheadProxyHandler.class);

    private static final Pattern RESOURCE_PATTERN = Pattern.compile("/s(\\d)/d(\\d+).ts$");

    private final Vertx _vertx;
    private final URI _source;
    private final HttpClient _httpClient;
    private final HttpProxy _proxy;
    private final ConcurrentHashSet<String> _prefetching = new ConcurrentHashSet<>();
    private final int _readAhead;

    private static final WeakHashMap<ProxyOptions, HttpClient> HTTP_CLIENT = new WeakHashMap<>();
    private static final WeakHashMap<ProxyOptions, HttpClient> HTTPS_CLIENT = new WeakHashMap<>();

    public ReadAheadProxyHandler(Vertx vertx, URI uri, ProxyOptions proxyOptions, int readAhead) {
        _vertx = vertx;
        _source = Objects.requireNonNull(uri);
        _readAhead = readAhead;

        boolean useSsl = "https".equals(_source.getScheme());
        final WeakHashMap<ProxyOptions, HttpClient> map = useSsl ? HTTPS_CLIENT : HTTP_CLIENT;
        synchronized (map) {
            _httpClient = map.computeIfAbsent(proxyOptions, options ->
                            vertx.createHttpClient(new HttpClientOptions()
                                    .setMaxPoolSize(20)
                                    .setProxyOptions(options)
                                    .setSsl(useSsl)
                                    .setTrustAll(true)));
        }

        _proxy = HttpProxy.reverseProxy(_httpClient).originSelector(httpServerRequest ->
                Future.succeededFuture(SocketAddress.inetSocketAddress(getPort(uri), uri.getHost())));
    }

    public URI source() {
        return _source;
    }

    public HttpClient httpClient() {
        return _httpClient;
    }

    private static int getPort(URI uri) {
        return uri.getPort() > 0 ? uri.getPort() : "https".equals(uri.getScheme()) ? 443 : 80;
    }

    @Override
    public void handle(RoutingContext context) {
        if (context.request().method() == HttpMethod.GET || context.request().method() == HttpMethod.HEAD) {
            try {
                HttpServerRequest request = context.request();
                URI normalised = new URI(null, null, request.path(), request.query(), null).normalize();
                if (normalised.getPath().startsWith("..")) {
                    context.next();
                    return;
                }

                URI target = _source.resolve(normalised);
                LOG.debug("target uri {}", target);
                if (!target.getPath().startsWith("/")) {
                    context.next();
                    return;
                }

                request.pause();
                _proxy.handle(new RequestWrapper(context, target));

                Matcher m = RESOURCE_PATTERN.matcher(target.getPath());
                if (m.find()) {
                    int sequence = Integer.parseUnsignedInt(m.group(2));
                    sequence += _readAhead;
                    StringBuilder sb = new StringBuilder();
                    sb.append("00000000");
                    sb.append(sequence);
                    String seq = sb.substring(sb.length() - m.group(2).length());

                    for (int q = 0; q < 4; q++) {
                        sb.setLength(0);
                        sb.append(target.getPath(), 0, m.start(1)).append(q).append("/d").append(seq).append(".ts");
                        final String uri = sb.toString();
                        if (_prefetching.add(uri)) {
                            Handler<Long> removeHandler = id -> _prefetching.remove(uri);
                            _httpClient.request(HttpMethod.GET, getPort(target), target.getHost(), uri)
                                    .onSuccess(prefetchRequest -> {
                                        //prefetchRequest.putHeader("Range", "bytes=0-512");
                                        prefetchRequest.send().onSuccess(response -> {
                                            _vertx.setTimer(20000, removeHandler);
                                            LOG.debug("Prefetched {} {}", uri, response.statusMessage());
                                        }).onFailure(ex -> {
                                            _vertx.setTimer(5000, removeHandler);
                                            LOG.warn("Failure to prefetch {}", uri, ex);
                                        });
                                    })
                                    .onFailure(ex -> {
                                        _vertx.setTimer(5000, removeHandler);
                                        LOG.warn("Failure to prefetch {}", uri, ex);
                                    });
                        }
                    }
                }

            } catch (Exception ex) {
                LOG.warn("Failed", ex);
                context.fail(ex);
            }
        } else {
            context.next();
        }
    }

    private static class RequestWrapper extends HttpServerRequestInternal implements HttpServerRequest {
        private final RoutingContext routingContext;
        private final URI _source;
        private final MultiMap _headers;

        private RequestWrapper(RoutingContext routingContext, URI source) {
            this.routingContext = routingContext;
            _source = source;
            _headers = MultiMap.caseInsensitiveMultiMap();
            _headers.addAll(routingContext.request().headers());
            _headers.set(HttpHeaders.HOST, source.getHost());
        }

        @Override
        public HttpServerRequest exceptionHandler(Handler<Throwable> handler) {
            routingContext.request().exceptionHandler(handler);
            return this;
        }

        @Override
        public HttpServerRequest handler(Handler<Buffer> handler) {
            routingContext.request().handler(handler);
            return this;
        }

        @Override
        public HttpServerRequest pause() {
            routingContext.request().pause();
            return this;
        }

        @Override
        public HttpServerRequest resume() {
            routingContext.request().resume();
            return this;
        }

        @Override
        public HttpServerRequest fetch(long amount) {
            routingContext.request().fetch(amount);
            return this;
        }

        @Override
        public HttpServerRequest endHandler(Handler<Void> endHandler) {
            routingContext.request().endHandler(endHandler);
            return this;
        }

        @Override
        public HttpVersion version() {
            return routingContext.request().version();
        }

        @Override
        public HttpMethod method() {
            return routingContext.request().method();
        }

        @Override
        public @Nullable String scheme() {
            return _source.getScheme();
        }

        @Override
        public String uri() {
            try {
                return new URI(null, null, _source.getRawPath(), _source.getRawQuery(), null).toString();
            } catch (URISyntaxException e) {
                LOG.warn("Failed", e);
                throw new RuntimeException(e);
            }
        }

        @Override
        public @Nullable String path() {
            return _source.getRawPath();
        }

        @Override
        public @Nullable String query() {
            return _source.getRawQuery();
        }

        @Override
        public @Nullable HostAndPort authority(boolean real) {
            return authority();
        }

        @Override
        public @Nullable HostAndPort authority() {
            return new HostAndPort() {
                @Override
                public String host() {
                    return _source.getHost();
                }

                @Override
                public int port() {
                    return _source.getPort();
                }
            };
        }

        @Override
        public @Nullable String host() {
            return _source.getHost();
        }

        @Override
        public long bytesRead() {
            return routingContext.request().bytesRead();
        }

        @Override
        public HttpServerResponse response() {
            return routingContext.response();
        }

        @Override
        public MultiMap headers() {
            return _headers;
        }

        @Override
        public HttpServerRequest setParamsCharset(String charset) {
            routingContext.request().setParamsCharset(charset);
            return this;
        }

        @Override
        public String getParamsCharset() {
            return routingContext.request().getParamsCharset();
        }

        @Override
        public MultiMap params(boolean semicolonIsNormalChar) {
            return routingContext.request().params(semicolonIsNormalChar);
        }

        @SuppressWarnings("removal")
        @Override
        @Deprecated
        public X509Certificate[] peerCertificateChain() throws SSLPeerUnverifiedException {
            return routingContext.request().peerCertificateChain();
        }

        @Override
        public String absoluteURI() {
            return routingContext.request().absoluteURI();
        }

        @Override
        public Future<Buffer> body() {
            return routingContext.request().body();
        }

        @Override
        public Future<Void> end() {
            return routingContext.request().end();
        }

        @Override
        public Future<NetSocket> toNetSocket() {
            return routingContext.request().toNetSocket();
        }

        @Override
        public HttpServerRequest setExpectMultipart(boolean expect) {
            routingContext.request().setExpectMultipart(expect);
            return this;
        }

        @Override
        public boolean isExpectMultipart() {
            return routingContext.request().isExpectMultipart();
        }

        @Override
        public HttpServerRequest uploadHandler(@Nullable Handler<HttpServerFileUpload> uploadHandler) {
            routingContext.request().uploadHandler(uploadHandler);
            return this;
        }

        @Override
        public MultiMap formAttributes() {
            return routingContext.request().formAttributes();
        }

        @Override
        public @Nullable String getFormAttribute(String attributeName) {
            return routingContext.request().getFormAttribute(attributeName);
        }

        @Override
        public Future<ServerWebSocket> toWebSocket() {
            return routingContext.request().toWebSocket();
        }

        @Override
        public boolean isEnded() {
            return routingContext.request().isEnded();
        }

        @Override
        public HttpServerRequest customFrameHandler(Handler<HttpFrame> handler) {
            routingContext.request().customFrameHandler(handler);
            return this;
        }

        @Override
        public HttpConnection connection() {
            return routingContext.request().connection();
        }

        @Override
        public HttpServerRequest streamPriorityHandler(Handler<StreamPriority> handler) {
            routingContext.request().streamPriorityHandler(handler);
            return this;
        }

        @Override
        public DecoderResult decoderResult() {
            return routingContext.request().decoderResult();
        }

        @Override
        public @Nullable Cookie getCookie(String name) {
            return routingContext.request().getCookie(name);
        }

        @Override
        public @Nullable Cookie getCookie(String name, String domain, String path) {
            return routingContext.request().getCookie(name, domain, path);
        }

        @Override
        public Set<Cookie> cookies(String name) {
            return routingContext.request().cookies(name);
        }

        @Override
        public Set<Cookie> cookies() {
            return routingContext.request().cookies();
        }

        @Override
        public Context context() {
            return (ContextInternal) ((HttpServerRequestInternal) routingContext.request()).context();
        }

        @Override
        public Object metric() {
            return ((HttpServerRequestInternal) routingContext.request()).metric();
        }
    }
}
