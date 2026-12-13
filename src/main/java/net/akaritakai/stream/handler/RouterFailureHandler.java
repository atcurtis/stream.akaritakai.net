package net.akaritakai.stream.handler;

import io.vertx.core.Handler;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.json.Json;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import net.akaritakai.stream.debug.TouchTimer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The router's failure handler. A client hanging up mid-response, such as a browser leaving a page while it loads,
 * is not an error: it is logged at debug. Other failures get a 500 when nothing has been sent yet, and are logged as
 * errors when the response was already under way.
 */
public class RouterFailureHandler implements Handler<RoutingContext> {
    private static final Logger LOG = LoggerFactory.getLogger(RouterFailureHandler.class);

    /**
     * Whether the failure is the client having gone away. Which exception that gives depends on timing: Vert.x's
     * "Connection was closed" once the connection is marked closed, Netty's ClosedChannelException, or an
     * IOException such as "Broken pipe" or "Connection reset by peer" from a write that was under way. Vert.x may
     * not have marked the connection closed yet, so an IOException after the head was sent counts too.
     */
    static boolean clientHungUp(RoutingContext event) {
        Throwable failure = event.failure();
        return failure instanceof ClosedChannelException || failure instanceof HttpClosedException
                || event.response().closed()
                || (failure instanceof IOException && event.response().headWritten());
    }

    @Override
    public void handle(RoutingContext event) {
        TouchTimer.of(event).ifPresent(touchTimer -> touchTimer.touch("failureHandler"));
        if (clientHungUp(event)) {
            LOG.debug("Client closed the connection, uri={}, {}: {}", event.request().uri(),
                    TouchTimer.of(event).orElse(null), String.valueOf(event.failure()));
        } else if (!event.response().headWritten()) {
            event.response().putHeader(HttpHeaders.CONTENT_TYPE, "application/json; charset=utf-8")
                    .setStatusCode(500)
                    .end(Json.encode(event.failure()));
        } else {
            LOG.error("Unhandled exception in router, uri={}, {}", event.request().uri(),
                    TouchTimer.of(event).orElse(null), event.failure());
        }
    }
}
