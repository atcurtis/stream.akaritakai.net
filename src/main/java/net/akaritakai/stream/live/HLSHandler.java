package net.akaritakai.stream.live;

import io.vertx.core.Handler;
import io.vertx.ext.web.RoutingContext;

import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentSkipListMap;

public class HLSHandler implements Handler<RoutingContext> {

    private final ConcurrentMap<String, Object> content;

    public HLSHandler() {
        content = new ConcurrentSkipListMap<>(String::compareTo);
    }

    @Override
    public void handle(RoutingContext event) {

    }
}
