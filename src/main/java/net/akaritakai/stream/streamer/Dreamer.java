package net.akaritakai.stream.streamer;

import io.lindstrom.m3u8.model.MasterPlaylist;
import io.lindstrom.m3u8.model.MediaPlaylist;
import io.lindstrom.m3u8.model.MediaSegment;
import io.lindstrom.m3u8.model.Variant;
import io.lindstrom.m3u8.parser.MasterPlaylistParser;
import io.lindstrom.m3u8.parser.MediaPlaylistParser;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.net.ProxyOptions;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.config.GlobalNames;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.scheduling.Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.text.DecimalFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

public class Dreamer {

    private static final Logger LOG = LoggerFactory.getLogger(Dreamer.class);

    private static final double FUDGE_FACTOR = 0.775;

    private final Vertx _vertx;
    private final String _name;
    private final MasterPlaylist _masterPlaylist;
    private final List<MediaPlaylist> _mediaPlaylist;
    private final List<List<Segment>> _mediaSegments;
    private final URI _masterPlaylistUri;
    private final URI[] _variantPlaylistUri;
    private CompletableFuture<Instant> _startTime;
    private Thread _dreamerThread;
    private volatile boolean _stopped;
    private volatile Duration _position;

    private static class Segment {
        final URI _uri;
        final MediaSegment _mediaSegment;
        boolean fetched;

        private Segment(Segment segment) {
            _uri = segment._uri;
            _mediaSegment = segment._mediaSegment;
        }
        private Segment(URI uri, MediaSegment mediaSegment) {
            _uri = uri;
            _mediaSegment = mediaSegment;
        }
    }

    public Dreamer(Dreamer old) {
        _vertx = old._vertx;
        _name = old._name;
        _masterPlaylist = old._masterPlaylist;
        _mediaPlaylist = old._mediaPlaylist;
        _mediaSegments = old._mediaSegments.stream()
                .map(variant -> variant.stream().map(Segment::new).toList()).toList();
        _masterPlaylistUri = old._masterPlaylistUri;
        _variantPlaylistUri = old._variantPlaylistUri;
    }

    public Dreamer(Vertx vertx, String name, String playlistUriString) throws IOException {
        _vertx = vertx;
        _name = String.valueOf(name);

        if (!playlistUriString.startsWith("http://") && !playlistUriString.startsWith("https://")) {
            if (playlistUriString.startsWith("/")) {
                playlistUriString = "https://sbam.online" + playlistUriString;
            } else {
                playlistUriString = "https://sbam.online/sbam/" + playlistUriString;
            }
        }
        _masterPlaylistUri = URI.create(playlistUriString
                .replace("https://sbam.online/", "https://lob.sjc1.vultrobjects.com/"));

        MasterPlaylistParser parser = new MasterPlaylistParser();
        LOG.info("Loading Playlist: {}", _masterPlaylistUri);
        URLConnection connection = _masterPlaylistUri.toURL().openConnection();
        try (InputStream is = connection.getInputStream()) {
            _masterPlaylist = parser.readPlaylist(is);
        }

        MediaPlaylistParser playlistParser = new MediaPlaylistParser();

        _mediaPlaylist = new ArrayList<>();
        _mediaSegments = new ArrayList<>();
        _variantPlaylistUri = new URI[_masterPlaylist.variants().size()];
        int i = 0;

        for (Variant variant : _masterPlaylist.variants()) {
            URI variantUri = _masterPlaylistUri.resolve(variant.uri());
            _variantPlaylistUri[i++] = variantUri;
            LOG.info("Loading Variant: {}", variantUri);
            connection = variantUri.toURL().openConnection();
            MediaPlaylist playlist;
            try (InputStream is = connection.getInputStream()) {
                playlist = playlistParser.readPlaylist(is);
            }
            _mediaPlaylist.add(playlist);
            List<Segment> segmentList = new ArrayList<>();
            _mediaSegments.add(segmentList);

            for (MediaSegment segment : playlist.mediaSegments()) {
                URI segmentUri = variantUri.resolve(segment.uri());
                segmentList.add(new Segment(segmentUri, segment));
            }
        }
        LOG.info("Completed loading playlist");
    }

    public MasterPlaylist masterPlaylist() {
        return _masterPlaylist;
    }

    public List<MediaPlaylist> mediaPlaylist() {
        return List.copyOf(_mediaPlaylist);
    }

    public List<MediaSegment> mediaSegments(int variant) {
        return _mediaSegments.get(variant).stream().map(s -> s._mediaSegment).toList();
    }

    public Instant startTime() {
        return Optional.ofNullable(_startTime).map(CompletableFuture::join).orElse(null);
    }

    public Duration position() {
        return _position;
    }

    public void start(Instant startAt, Duration startDelay, Duration seekTime) {
        if (_dreamerThread != null) {
            throw new IllegalStateException();
        }
        _startTime = new CompletableFuture<>();
        LOG.info("invoking start");
        _dreamerThread = new Thread(() -> {
            try {
                dreamer(startAt, startDelay, seekTime);
            } catch (Exception ex) {
                LOG.error("Dreamer fail", ex);
            }
        });
        _dreamerThread.start();
    }

    public void stop() throws InterruptedException {
        _stopped = true;
        _dreamerThread.join();
    }

    private boolean prefetchUris(WebClient client, URI[] uris) {
        if (uris.length == 0) {
            return false;
        }
        try {
            List<Future<?>> futures = new ArrayList<>(uris.length);
            for (int i = 0; i < uris.length; i++) {
                URI uri = uris[i];

                // Timing based prefetching doesn't work well because playlists are not accurate
                if (true) continue;

                futures.add(client.get(443, uri.getHost(), uri.getPath())
                        .virtualHost(uri.getHost())
                        .timeout(5000)
                        .putHeader("Range", "bytes=0-512")
                        .send()
                        .onSuccess(response -> LOG.info("prefetched: {}", uri))
                        .onFailure(ex -> LOG.info("Exception prefetching: {}", uri, ex)));
            }
            //CompositeFutureImpl.all(futures.toArray(new Future[0]))
            //        .toCompletionStage().toCompletableFuture().join();
            return true;
        } catch (Exception ex) {
            LOG.warn("One or more failed to fetch: {}",
                    String.join(", ", Stream.of(uris).map(Objects::toString).toString()), ex);
        }
        return false;
    }

    private void fetchSegments(WebClient client) {
        List<URI> uris = new ArrayList<>(_segments.length);
        for (Segment segment : _segments) {
            if (!segment.fetched) {
                LOG.info("Fetching segment: {}", segment._uri);
                uris.add(segment._uri);
            }
        }
        if (prefetchUris(client, uris.toArray(new URI[0]))) {
            for (Segment segment : _segments) {
                segment.fetched = true;
            }
        }
    }

    private static double min(double[] values) {
        double value = Double.MAX_VALUE;
        for (double test : values) {
            value = Math.min(value, test);
        }
        return value;
    }

    private static double max(double[] values) {
        double value = 0;
        for (double test : values) {
            value = Math.max(value, test);
        }
        return value;
    }

    private static boolean end(Collection<Iterator<Segment>> list) {
        return list.stream().noneMatch(Iterator::hasNext);
    }

    private boolean needsAdvance(double position) {
        for (int i = 0; i < _segmentEndTime.length; i++) {
            if (_segmentTime[i] <= position + 1) {
                Iterator<Segment> it = _segmentIterators.get(i);
                if (it.hasNext()) {
                    return true;
                }
            }
        }
        return false;
    }

    private void advanceTo(double position) {
        for (int i = 0; i < _segmentEndTime.length; i++) {
            if (_segmentTime[i] <= position + 1) {
                _segmentTime[i] = _segmentEndTime[i];

                Iterator<Segment> it = _segmentIterators.get(i);
                if (it.hasNext()) {
                    Segment segment = it.next();
                    _segments[i] = segment;
                    _segmentEndTime[i] += segment._mediaSegment.duration() * FUDGE_FACTOR;
                }
            }
        }
    }

    private double[] _segmentTime;
    private double[] _segmentEndTime;
    private List<Iterator<Segment>> _segmentIterators;
    private Segment[] _segments;
    double _elapsedTime;

    private static double nanosToSecond(long nanos) {
        return nanos / 1_000_000_000.0;
    }

    private static long secondsToNanos(double seconds) {
        return Math.round(seconds * 1_000_000_000);
    }

    private static final DecimalFormat X_FORMAT = new DecimalFormat("00.000");

    private static String secondsToTime(double seconds) {
        long millis = Math.round(seconds * 1000);
        long minutes = millis / 60000L;
        millis = millis % 60000L;
        return String.format("%d:%S", minutes, X_FORMAT.format(millis / 1000.0));
    }

    private void dreamer(Instant startAt, Duration startDelay, Duration seekTime) throws IOException, InterruptedException {
        ChatManagerMBean chatManager = Utils.beanProxy(GlobalNames.chatManagerName, ChatManagerMBean.class);
        WebClientOptions options = new WebClientOptions()
                .setUserAgent("XDreamer/1.0.0")
                .setProxyOptions(new ProxyOptions()
                        .setHost("127.0.0.1")
                        .setPort(3128))
                .setSsl(true).setTrustAll(true)
                .setKeepAlive(true)
                .setKeepAliveTimeout(60);
        WebClient client = WebClient.create(_vertx, options);
        try {
            _segmentIterators = _mediaSegments.stream().map(List::iterator).toList();
            _segments = new Segment[_segmentIterators.size()];
            _segmentTime = new double[_segments.length];
            _segmentEndTime = new double[_segments.length];

            for (int i = 0; i < _segmentEndTime.length; i++) {
                _segments[i] = _segmentIterators.get(i).next();
                _segmentEndTime[i] += _segments[i]._mediaSegment.duration() * FUDGE_FACTOR;
            }

            if (seekTime == null || seekTime.isNegative()) {
                _elapsedTime = 0;
            } else {
                _elapsedTime = nanosToSecond(seekTime.toNanos());
            }

            LOG.info("advancing to position: {}", _elapsedTime);
            // Advance to the appropriate position
            while (needsAdvance(_elapsedTime)) {
                advanceTo(_elapsedTime);
            }

            LOG.info("Prefetch segments");
            fetchSegments(client);
            URI[] uris = new URI[_variantPlaylistUri.length + 1];
            System.arraycopy(_variantPlaylistUri, 0, uris, 1, _variantPlaylistUri.length);
            uris[0] = _masterPlaylistUri;
            LOG.info("Prefetch playlists");
            prefetchUris(client, uris);

            startAt = Optional.ofNullable(startAt).orElseGet(Instant::now)
                            .plus(startDelay != null ? startDelay : Duration.ZERO);
            LOG.info("starting at: {}", startAt);

            _startTime.complete(startAt);

            Instant preStart = startAt.minus(5, ChronoUnit.SECONDS);
            Instant now;
            while (preStart.isAfter(now = Instant.now())) {
                LOG.info("Waiting for start time");
                if (_stopped) {
                    return;
                }
                Duration sleepMax = Duration.between(now, preStart);

                if (sleepMax.toMillis() > 5000) {
                    sleepMax = Duration.of(5, ChronoUnit.SECONDS);
                }
                if (sleepMax.isNegative() || sleepMax.isZero()) {
                    break;
                }
                Thread.sleep(sleepMax.toMillis());
                //Thread.sleep(sleepMax);
            }

            LOG.info("Prefetch segments");
            fetchSegments(client);
            prefetchUris(client, uris);

            if (startAt.isAfter(now = Instant.now())) {
                LOG.info("Sleep before start");
                Thread.sleep(Duration.between(now, startAt).toMillis());
                //Thread.sleep(Duration.between(now, startAt));
            }

            chatManager.sendMessage(ChatSendRequest.builder()
                    .messageType(ChatMessageType.TEXT)
                    .nickname("😈")
                    .message("Playing video: " + _name)
                    .build());

            for (; !_stopped; now = Instant.now()) {
                _elapsedTime = nanosToSecond(Duration.between(_startTime.join(), now).toNanos());
                LOG.info("Current elapsed time: {}", secondsToTime(_elapsedTime));

                if (needsAdvance(_elapsedTime)) {
                    do {
                        advanceTo(_elapsedTime);
                    } while (_stopped || needsAdvance(_elapsedTime));
                    continue;
                }

                fetchSegments(client);
                _position = Duration.of(secondsToNanos(_elapsedTime), ChronoUnit.NANOS);

                double minTime = min(_segmentTime);
                if (minTime > _elapsedTime) {
                    long millis = Math.min(Math.round((minTime - _elapsedTime) * 500), 1000);
                    if (millis > 0) {
                        Thread.sleep(millis);
                        continue;
                    }
                }
                double maxTime = min(_segmentEndTime);
                if (maxTime > _elapsedTime - 2) {
                    long millis = Math.min(Math.round((maxTime - _elapsedTime - 2) * 1000), 1000);
                    if (millis > 0) {
                            Thread.sleep(millis);
                    }
                }
                if (max(_segmentEndTime) < _elapsedTime) {
                    break;
                }
            }
        } finally {
            _startTime.cancel(false);
            _startTime = null;
            _position = null;
            client.close();
        }
    }
}
