package net.akaritakai.stream.streamer;

import io.lindstrom.m3u8.model.MultivariantPlaylist;
import io.lindstrom.m3u8.model.MediaPlaylist;
import io.lindstrom.m3u8.model.MediaSegment;
import io.lindstrom.m3u8.model.Variant;
import io.lindstrom.m3u8.parser.MultivariantPlaylistParser;
import io.lindstrom.m3u8.parser.MediaPlaylistParser;

import io.vertx.core.*;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.*;
import io.vertx.core.streams.WriteStream;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.handler.ReadAheadProxyHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public class PrefetchMedia {

    private static final Logger LOG = LoggerFactory.getLogger(PrefetchMedia.class);

    private final Vertx _vertx;
    private final ConfigData _config;
    private final Map<String, ReadAheadProxyHandler> _clientMap;

    private final HttpClient _defaultHttpClient;
    private final HttpClient _defaultHttpsClient;

    private static final int PLAYLIST_TIMEOUT_SECONDS = 5;

    private final URI _localhost;

    public PrefetchMedia(PrefetchMedia prefetchMedia, Map<String, ReadAheadProxyHandler> clientMap) {
        this(prefetchMedia._vertx, prefetchMedia._config, clientMap,
                prefetchMedia._defaultHttpClient, prefetchMedia._defaultHttpsClient);
    }

    public PrefetchMedia(Vertx vertx, ConfigData config, Map<String, ReadAheadProxyHandler> clientMap) {
        this(vertx, config, clientMap,
                vertx.createHttpClient(new HttpClientOptions()
                        .setSsl(false)
                        .setTrustAll(true),
                        new PoolOptions().setHttp1MaxSize(20)),
                vertx.createHttpClient(new HttpClientOptions()
                        .setSsl(true)
                        .setTrustAll(true),
                        new PoolOptions().setHttp1MaxSize(20)));
    }

    PrefetchMedia(Vertx vertx, ConfigData config, Map<String, ReadAheadProxyHandler> clientMap,
                         HttpClient defaultHttpClient, HttpClient defaultHttpsClient) {
        _vertx = vertx;
        _config = config;
        _clientMap = clientMap;
        _defaultHttpClient = defaultHttpClient;
        _defaultHttpsClient = defaultHttpsClient;
        try {
            _localhost = new URI("http", null, "127.0.0.1", config.getPort(), "/", null, null);
            LOG.info("localhost = {}", _localhost);
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Seeds the proxy cache for a stream. Loads the master playlist and its variant playlists, then, in the
     * background, fetches {@code proxyReadAhead} segments of each variant, starting at the segment that holds
     * {@code seekTime}.
     *
     * @param playlistUriString the master playlist: a URL, or a path on this server
     * @param seekTime where playback will start in the media; null for the beginning
     * @throws RuntimeException if a playlist cannot be loaded or parsed
     */
    public void prefetch(String playlistUriString, @Nullable Duration seekTime) {
        int readAhead = _config.getProxyReadAhead();
        URI masterPlaylistUri;
        HttpClient httpClient;
        boolean isHttps;
        if (!(isHttps = playlistUriString.startsWith("https://")) && !playlistUriString.startsWith("http://")) {
            String uri = playlistUriString.startsWith("/") ? playlistUriString : "/" + playlistUriString;
            URI targetUri = null;
            ReadAheadProxyHandler handler = null;

            for (Map.Entry<String, ReadAheadProxyHandler> entry : _clientMap.entrySet()) {
                if (uri.startsWith(entry.getKey())) {
                    targetUri = entry.getValue().source().resolve(uri.substring(entry.getKey().length()));
                    handler = entry.getValue();
                    break;
                }
            }

            if (targetUri == null) {
                masterPlaylistUri = _localhost.resolve(uri);
                httpClient = _defaultHttpClient;
            } else {
                masterPlaylistUri = targetUri;
                httpClient = handler.httpClient();
            }
        } else {
            masterPlaylistUri = URI.create(playlistUriString);
            httpClient = isHttps ? _defaultHttpsClient : _defaultHttpClient;
        }

        LOG.info("Prefetch: loading playlist {} (seek {})", masterPlaylistUri, seekTime);
        MultivariantPlaylistParser masterParser = new MultivariantPlaylistParser();
        MultivariantPlaylist masterPlaylist = Streamer.join(
                fetchText(httpClient, masterPlaylistUri)
                        .compose(text -> parse(masterParser::readPlaylist, masterPlaylistUri, text))
                        .timeout(PLAYLIST_TIMEOUT_SECONDS, TimeUnit.SECONDS));

        MediaPlaylistParser mediaParser = new MediaPlaylistParser();
        List<URI> variantUris = new ArrayList<>();
        List<Future<MediaPlaylist>> variantPlaylists = new ArrayList<>();
        for (Variant variant : masterPlaylist.variants()) {
            URI variantUri = masterPlaylistUri.resolve(variant.uri());
            variantUris.add(variantUri);
            variantPlaylists.add(fetchText(httpClient, variantUri)
                    .compose(text -> parse(mediaParser::readPlaylist, variantUri, text)));
        }
        Streamer.join(Future.all(variantPlaylists).timeout(PLAYLIST_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        LOG.info("Prefetch: loaded {} variant playlists for {}", variantUris.size(), masterPlaylistUri);

        List<Future<Void>> fetches = new ArrayList<>();
        for (int v = 0; v < variantUris.size(); v++) {
            URI variantUri = variantUris.get(v);
            List<MediaSegment> segments = variantPlaylists.get(v).result().mediaSegments();
            int first = firstSegmentAt(segments, seekTime);
            for (int i = first; i < Math.min(segments.size(), first + readAhead); i++) {
                URI segmentUri = variantUri.resolve(segments.get(i).uri());
                fetches.add(fetch(httpClient, segmentUri, response -> {
                    if (response.statusCode() != 200) {
                        LOG.warn("Prefetch: {} returned {}", segmentUri, response.statusCode());
                    }
                    return response.pipeTo(new BitBucket());
                })
                        .onSuccess(ignore -> LOG.debug("Prefetch: fetched {}", segmentUri))
                        .onFailure(ex -> LOG.warn("Prefetch: failed to fetch {}", segmentUri, ex)));
            }
        }
        Future.join(fetches)
                .onComplete(ignore -> LOG.info("Prefetch: finished {} segments for {}", fetches.size(), masterPlaylistUri));
    }

    /**
     * The index of the segment playing at {@code seekTime}, found by adding up segment durations;
     * {@code segments.size()} when the seek time is at or past the end.
     */
    static int firstSegmentAt(List<MediaSegment> segments, @Nullable Duration seekTime) {
        if (seekTime == null) {
            return 0;
        }
        double seekSeconds = seekTime.toMillis() / 1000.0;
        double end = 0;
        for (int i = 0; i < segments.size(); i++) {
            end += segments.get(i).duration();
            if (seekSeconds < end) {
                return i;
            }
        }
        return segments.size();
    }

    private interface Parser<T> {
        T parse(String text) throws IOException;
    }

    private static <T> Future<T> parse(Parser<T> parser, URI uri, String text) {
        try {
            return Future.succeededFuture(parser.parse(text));
        } catch (IOException | RuntimeException e) {
            return Future.failedFuture(new IllegalStateException("Cannot parse playlist " + uri + ": " + e.getMessage(), e));
        }
    }

    private Future<String> fetchText(HttpClient httpClient, URI uri) {
        return fetch(httpClient, uri, response -> response.body().compose(body -> response.statusCode() == 200
                ? Future.succeededFuture(body.toString(StandardCharsets.UTF_8))
                : Future.failedFuture(new IllegalStateException("GET " + uri + " returned " + response.statusCode()))));
    }

    /**
     * Requests uri and hands the response to reader as it arrives. A reader added to the returned future instead
     * could come too late: the body isn't kept for it, so it would look empty.
     */
    private <T> Future<T> fetch(HttpClient httpClient, URI uri, Function<HttpClientResponse, Future<T>> reader) {
        return httpClient.request(HttpMethod.GET, uri.getPort(), uri.getHost(), uri.getRawPath())
                .compose(request -> request.send().compose(reader));
    }

    private static class BitBucket implements WriteStream<Buffer> {
        @Override
        public WriteStream<Buffer> exceptionHandler(@Nullable Handler<Throwable> handler) {
            return this;
        }

        @Override
        public Future<Void> write(Buffer data) {
            return Future.succeededFuture();
        }

        @Override
        public Future<Void> end() {
            return Future.succeededFuture();
        }

        @Override
        public WriteStream<Buffer> setWriteQueueMaxSize(int maxSize) {
            return this;
        }

        @Override
        public boolean writeQueueFull() {
            return false;
        }

        @Override
        public WriteStream<Buffer> drainHandler(@Nullable Handler<Void> handler) {
            return this;
        }
    }
}
