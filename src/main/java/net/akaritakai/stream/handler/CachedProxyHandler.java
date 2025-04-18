package net.akaritakai.stream.handler;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import com.github.benmanes.caffeine.cache.Scheduler;
import io.vertx.core.Context;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.file.FileSystem;
import io.vertx.core.file.OpenOptions;
import io.vertx.core.http.*;
import io.vertx.core.streams.ReadStream;
import io.vertx.core.streams.WriteStream;
import io.vertx.ext.web.RoutingContext;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.units.qual.K;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class CachedProxyHandler implements Handler<RoutingContext> {

    private static final Logger LOG = LoggerFactory.getLogger(CachedProxyHandler.class);

    private final URI _target;
    private final Context _vertxContext;
    private final FileSystem _fileSystem;
    private final File _directory;
    private final HttpClient _httpClient;
    private final AsyncCache<URI, Entry> _cache;
    private long _serveFromMemoryMillis;

    public CachedProxyHandler(Context vertxContext, HttpClient httpClient) {
        _vertxContext = vertxContext;
        _httpClient = httpClient;
        _cache = Caffeine.newBuilder()
                .maximumSize(maxEntries)
                .maximumWeight(maxCapacity)
                .weigher(this::weigher)
                .evictionListener(this::onEviction)
                .expireAfterWrite(expireAfterWrite)
                .expireAfterAccess(expireAfterAccess)
                .executor(task -> _vertxContext.runOnContext(unused -> task.run()))
                .scheduler(Scheduler.systemScheduler())
                .recordStats()
                .buildAsync();
        _vertxContext.owner().setPeriodic(60_000L, id ->
                LOG.info("Proxy Stats: {}", _cache.synchronous().stats()));
    }

    private int weigher(URI key, Entry entry) {
        return (int) entry.getReadEntry().size();
    }

    private void onEviction(@Nullable URI key, @Nullable Entry entry, RemovalCause removalCause) {
        if (entry != null) {
            entry.evict();
        }
    }

    protected URI createURI(HttpServerRequest request) {
        //return URI.create(request.absoluteURI();
        URI uri = URI.create(request.uri()).normalize();
        if (uri.getRawPath().startsWith("..")) {
            return null;
        }
        return _target.resolve(uri);
    }

    @Override
    public void handle(RoutingContext context) {
        if (context.request().method() != HttpMethod.HEAD
                && context.request().method() != HttpMethod.GET) {
            context.next();
            return;
        }
        URI uri = createURI(context.request());
        if (uri == null) {
            context.next();
            return;
        }
        CompletableFuture<Entry> future = _cache.get(uri, this::loadEntry);
        if (future.isDone()) {
            sendResponse(context, future.join());
        } else {
            context.request().pause();
            future.thenAcceptAsync(entry ->
                    sendResponse(context, entry)
            , task -> _vertxContext.runOnContext(unused -> task.run()));
        }
    }

    private static final Set<@org.jetbrains.annotations.NotNull CharSequence> KEEP_HEADERS = new TreeSet<>(Set
            .of(HttpHeaders.CONTENT_TYPE,
                    HttpHeaders.EXPIRES, HttpHeaders.CONTENT_LENGTH, HttpHeaders.ETAG));

    private void sendResponse(RoutingContext context, Entry e) {
        ReadEntry entry = e.getReadEntry();
        HttpServerResponse response = context.response();

        e._headers.forEach((header, value) -> {
            switch (header.toLowerCase(Locale.US)) {
                case "content-encoding":
                case "content-length":
                case "content-type":
                case "etag":
                case "expires":
                    break;
                default:
                    return;
            }
            response.putHeader(header, value);;
        });

        URI uri = URI.create(context.request().absoluteURI());
        response.putHeader(HttpHeaders.CONTENT_LOCATION, uri.getPath());

        if (!response.headers().contains(HttpHeaders.CONTENT_LENGTH)) {
            response.setChunked(true);
        }

        response.setStatusCode(e._statusCode);
        response.setStatusMessage(e._statusMessage);

        if (entry.isOnDisk()) {
            context.response().sendFile(entry.getFileName());
        } else {
            context.response().send(entry.getReadStream());
        }
    }

    protected RequestOptions adjustRequestOptions(RequestOptions requestOptions) {
        return requestOptions;
    }

    private CompletableFuture<Entry> loadEntry(URI uri, Executor executor) {
        return _vertxContext.executeBlocking(() ->
            new RequestOptions()
                    .setAbsoluteURI(uri.toURL())
        ).map(this::adjustRequestOptions).compose(
                _httpClient::request
        ).compose(httpRequest -> {
            httpRequest.putHeader("", "");
            return httpRequest.send();
        }).map(httpResponse -> {
            Entry entry = new Entry(uri);
            entry._headers = httpResponse.headers();
            entry._statusCode = httpResponse.statusCode();
            entry._statusMessage = httpResponse.statusMessage();

            httpResponse.pipeTo(entry.getWriteStream())
                    .onSuccess(entry::done)
                    .onFailure(entry::fail);
             return entry;
        }).toCompletionStage().toCompletableFuture();
    }


    private class Entry {

        private final URI uri;
        public int _statusCode;
        public String _statusMessage;
        MultiMap _headers;
        private ChunkedContentChain _content;
        private File file;
        private volatile ReadEntry _readEntry;
        private volatile boolean _evicted;

        private Entry(URI uri) {
            this.uri = uri;
            _content = new ChunkedContentChain();
            _readEntry = ReadEntry.of(_content);
        }

        ReadEntry getReadEntry() {
            return _readEntry;
        }

        WriteStream<Buffer> getWriteStream() {
            return _content.writeStream();
        }

        void fail(Throwable throwable) {
            //invalidate this, somehow
            _cache.asMap().remove(uri, this);
        }

        void done(Void unused) {
            // copy the file to disk
            File f = new File( _directory, UUID.randomUUID().toString());
            _fileSystem.open(f.getAbsolutePath(), new OpenOptions().setCreateNew(true).setWrite(true))
                    .onSuccess(file -> {
                        _content.readStream().pipeTo(file)
                                .onSuccess(aVoid -> written(f))
                                .onFailure(ex -> _fileSystem.delete(f.getAbsolutePath()));
                    });
        }

        private void written(File f) {
            file = f;
            _vertxContext.owner().setTimer(_serveFromMemoryMillis, id -> {
                _readEntry = ReadEntry.of(f);
                if (_evicted) {
                    evict();
                } else {
                    _content = null;
                }
            });
        }

        void evict() {
            _evicted = true;
            // enqueue  a task to delete the file.
            _fileSystem.delete(file.getAbsolutePath());
        }
    }

    private static abstract class ReadEntry {
        abstract boolean isOnDisk();
        abstract String getFileName();
        abstract ReadStream<Buffer> getReadStream();
        abstract long size();

        static ReadEntry of(File file) {
            return new ReadEntry() {
                @Override
                boolean isOnDisk() {
                    return true;
                }

                @Override
                String getFileName() {
                    return file.getAbsolutePath();
                }

                @Override
                ReadStream<Buffer> getReadStream() {
                    throw new UnsupportedOperationException();
                }

                @Override
                long size() {
                    return file.length();
                }
            };
        }

        static ReadEntry of(ChunkedContentChain content) {
            return new ReadEntry() {
                @Override
                boolean isOnDisk() {
                    return false;
                }

                @Override
                String getFileName() {
                    throw new UnsupportedOperationException();
                }

                @Override
                ReadStream<Buffer> getReadStream() {
                    return content.readStream();
                }

                @Override
                long size() {
                    return content.sum();
                }
            };
        }
    }
}
