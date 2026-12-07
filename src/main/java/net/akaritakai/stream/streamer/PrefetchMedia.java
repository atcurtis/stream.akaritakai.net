package net.akaritakai.stream.streamer;

import io.lindstrom.m3u8.model.MasterPlaylist;
import io.lindstrom.m3u8.model.MediaPlaylist;
import io.lindstrom.m3u8.model.MediaSegment;
import io.lindstrom.m3u8.model.Variant;
import io.lindstrom.m3u8.parser.MasterPlaylistParser;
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
import java.io.BufferedReader;
import java.io.StringReader;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class PrefetchMedia {

    private static final Logger LOG = LoggerFactory.getLogger(PrefetchMedia.class);

    private final Vertx _vertx;
    private final ConfigData _config;
    private final Map<String, ReadAheadProxyHandler> _clientMap;

    private final HttpClient _defaultHttpClient;
    private final HttpClient _defaultHttpsClient;

    private final URI _localhost;

    public PrefetchMedia(PrefetchMedia prefetchMedia, Map<String, ReadAheadProxyHandler> clientMap) {
        this(prefetchMedia._vertx, prefetchMedia._config, clientMap,
                prefetchMedia._defaultHttpClient, prefetchMedia._defaultHttpsClient);
    }

    public PrefetchMedia(Vertx vertx, ConfigData config, Map<String, ReadAheadProxyHandler> clientMap) {
        this(vertx, config, clientMap,
                vertx.createHttpClient(new HttpClientOptions()
                        .setMaxPoolSize(20)
                        .setSsl(false)
                        .setTrustAll(true)),
                vertx.createHttpClient(new HttpClientOptions()
                        .setMaxPoolSize(20)
                        .setSsl(true)
                        .setTrustAll(true)));
    }

    private PrefetchMedia(Vertx vertx, ConfigData config, Map<String, ReadAheadProxyHandler> clientMap,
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

    public void prefetch(String playlistUriString) {
        try {
            prefetch0(playlistUriString);
        } catch (Exception ex) {
            LOG.warn("Exception loading playlists for {}", playlistUriString, ex);
        }
    }

    public void prefetch0(String playlistUriString) throws MalformedURLException {
        int preloadSegments = _config.getProxyReadAhead();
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

        MasterPlaylistParser parser = new MasterPlaylistParser();
        LOG.info("Loading Playlist: {}", masterPlaylistUri);

        Future<MasterPlaylist> masterPlaylistFuture = send(httpClient, masterPlaylistUri)
                .compose((HttpClientResponse response) -> {
                    LOG.info("preparing to receive response for {}", masterPlaylistUri);
                    return response.body().map((Buffer buffer) -> {
                        try(StringReader reader = new StringReader(buffer.toString(StandardCharsets.UTF_8))) {
                            return parser.readPlaylist(new BufferedReader(reader));
                        } catch (Exception ex) {
                            LOG.warn("parse fail", ex);
                            throw new RuntimeException(ex);
                        }
                    });
                });
        MasterPlaylist masterPlaylist = Streamer.join(masterPlaylistFuture.timeout(5, TimeUnit.SECONDS));

        MediaPlaylistParser playlistParser = new MediaPlaylistParser();
        ArrayList<Map.Entry<URI, Future<MediaPlaylist>>> mediaFutures = new ArrayList<>();
        for (Variant variant : masterPlaylist.variants()) {
            URI variantUri = masterPlaylistUri.resolve(variant.uri());
            LOG.info("Loading Variant: {}", variantUri);

            mediaFutures.add(new AbstractMap.SimpleImmutableEntry<>(variantUri,
                    send(httpClient, variantUri)
                            .compose((HttpClientResponse response) -> {
                                LOG.info("preparing to receive response for {}", variantUri);
                                return response.body().map((Buffer buffer) -> {
                                    try (StringReader reader = new StringReader(buffer.toString(StandardCharsets.UTF_8))) {
                                        return playlistParser.readPlaylist(new BufferedReader(reader));
                                    } catch (Exception ex) {
                                        LOG.warn("parse fail", ex);
                                        throw new RuntimeException(ex);
                                    }
                                });
                            })));
        }

        CompositeFuture metaDataLoaded =
                Future.all(mediaFutures.stream().map(Map.Entry::getValue).toList());
        metaDataLoaded
                .compose(aVoid -> {
                    ArrayList<Future<CompositeFuture>> fetchFutures = new ArrayList<>();
                    for (Map.Entry<URI, Future<MediaPlaylist>> entry : mediaFutures) {
                        URI variantUri = entry.getKey();
                        fetchFutures.add(entry.getValue()
                                .compose((MediaPlaylist playlist) -> {
                                    LOG.info("Handling playlist for variant: {}", variantUri);
                                    int segmentRemain = preloadSegments;
                                    ArrayList<Future<Void>> segments = new ArrayList<>();
                                    for (MediaSegment segment : playlist.mediaSegments()) {
                                        if (segmentRemain-- <= 0) {
                                            break;
                                        }
                                        URI segmentUri = variantUri.resolve(segment.uri());
                                        segments.add(
                                                send(httpClient, segmentUri)
                                                        .compose(httpClientResponse -> {
                                                            LOG.info("Prefetching segment {}", segmentUri);
                                                            return httpClientResponse.pipeTo(new BitBucket());
                                                        })
                                                        .onSuccess(body -> {
                                                            LOG.info("Fetch completed for {}", segmentUri);
                                                        }));
                                    }
                                    return Future.all(segments);
                                })
                                .onFailure(ex -> LOG.warn("Failed to load segment list for {}", variantUri, ex)));
                    }
                    return Future.all(fetchFutures);
                })
                .onSuccess(ignore -> LOG.info("Completed preloading segments"))
                .onFailure(ex -> LOG.warn("Error preloading segments", ex));

        metaDataLoaded.timeout(5, TimeUnit.SECONDS).toCompletionStage().toCompletableFuture().join();
        LOG.info("Completed loading playlist");
    }

    private Future<HttpClientResponse> send(HttpClient httpClient, URI uri) {
        return httpClient.request(HttpMethod.GET, uri.getPort(), uri.getHost(), uri.getRawPath())
                .compose(HttpClientRequest::send);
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
        public void write(Buffer data, Handler<AsyncResult<Void>> handler) {
            handler.handle(Future.succeededFuture());
        }

        @Override
        public void end(Handler<AsyncResult<Void>> handler) {
            handler.handle(Future.succeededFuture());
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
