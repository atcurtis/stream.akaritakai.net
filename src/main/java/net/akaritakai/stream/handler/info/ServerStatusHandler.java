package net.akaritakai.stream.handler.info;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.info.ServerStats;
import net.akaritakai.stream.models.info.ServerStatusRequest;
import org.apache.commons.lang3.Validate;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Handles "POST /server/status": once the key checks out, it streams one JSON line of server stats straight
 * away and then every periodMs, until the client goes away. A sample whose JSON is the same as the last one
 * written on this connection isn't written again.
 */
public class ServerStatusHandler extends AbstractHandler<ServerStatusRequest> {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final Vertx vertx;
    private final Supplier<ServerStats> sampler;
    private final long periodMs;

    public ServerStatusHandler(Vertx vertx, CheckAuth auth, Supplier<ServerStats> sampler, long periodMs) {
        super(ServerStatusRequest.class, auth);
        this.vertx = vertx;
        this.sampler = sampler;
        this.periodMs = periodMs;
    }

    @Override
    protected void validateRequest(ServerStatusRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getKey(), "key cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ServerStatusRequest request,
                                    HttpServerResponse response) {
        response.setStatusCode(200)
                .setChunked(true)
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/x-ndjson")
                .putHeader(HttpHeaders.CACHE_CONTROL, "no-store");

        AtomicBoolean open = new AtomicBoolean(true);
        long[] timer = {-1};
        String[] lastSent = {null};
        Runnable close = () -> {
            if (open.compareAndSet(true, false)) {
                vertx.cancelTimer(timer[0]);
                LOG.info("Server status listener from {} closed", Util.describeClient(httpRequest));
            }
        };
        Runnable send = () -> {
            if (!open.get()) {
                return;
            }
            try {
                String json = OBJECT_MAPPER.writeValueAsString(sampler.get());
                if (json.equals(lastSent[0])) {
                    return;
                }
                lastSent[0] = json;
                response.write(json + "\n").onFailure(e -> close.run());
            } catch (Exception e) {
                LOG.warn("Couldn't write server status", e);
                close.run();
            }
        };
        response.closeHandler(ignored -> close.run());
        response.exceptionHandler(ignored -> close.run());
        LOG.info("Server status listener from {}", Util.describeClient(httpRequest));
        send.run();
        if (open.get()) {
            timer[0] = vertx.setPeriodic(periodMs, ignored -> send.run());
        }
    }
}
