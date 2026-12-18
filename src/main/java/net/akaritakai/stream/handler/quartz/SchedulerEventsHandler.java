package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Context;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.quartz.request.SchedulerEventsRequest;
import net.akaritakai.stream.scheduling.SchedulerEvents;
import org.apache.commons.lang3.Validate;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Keeps the response open and writes one line of JSON per scheduler event (see {@link SchedulerEvents}),
 * starting with {"event":"connected"}, until the client goes away. The dashboard refreshes on each.
 */
public class SchedulerEventsHandler extends AbstractHandler<SchedulerEventsRequest> {
    private static final String CONNECTED = "{\"event\":\"connected\"}\n";

    private final Vertx vertx;
    private final SchedulerEvents events;

    public SchedulerEventsHandler(Vertx vertx, CheckAuth checkAuth, SchedulerEvents events) {
        super(SchedulerEventsRequest.class, checkAuth);
        this.vertx = vertx;
        this.events = events;
    }

    @Override
    protected void validateRequest(SchedulerEventsRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getKey(), "key cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, SchedulerEventsRequest request,
                                    HttpServerResponse response) {
        response.setStatusCode(200)
                .setChunked(true)
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/x-ndjson")
                .putHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.write(CONNECTED);

        // Events arrive on Quartz's threads; write them on this request's context.
        Context context = vertx.getOrCreateContext();
        AtomicBoolean open = new AtomicBoolean(true);
        AtomicReference<Runnable> unsubscribe = new AtomicReference<>();
        Runnable close = () -> {
            if (open.compareAndSet(true, false)) {
                unsubscribe.get().run();
                LOG.info("Scheduler event listener from {} closed", Util.describeClient(httpRequest));
            }
        };
        unsubscribe.set(events.subscribe(line -> context.runOnContext(ignored -> {
            if (open.get()) {
                response.write(line + "\n").onFailure(e -> close.run());
            }
        })));
        response.closeHandler(ignored -> close.run());
        response.exceptionHandler(ignored -> close.run());
        LOG.info("Scheduler event listener from {}", Util.describeClient(httpRequest));
    }
}
