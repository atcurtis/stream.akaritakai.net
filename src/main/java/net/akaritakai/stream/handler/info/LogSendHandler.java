package net.akaritakai.stream.handler.info;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Handler;
import io.vertx.core.http.ServerWebSocket;
import io.vertx.ext.web.RoutingContext;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.log.DashboardLogAppender;
import net.akaritakai.stream.models.info.LogSendRequest;
import org.apache.commons.lang3.Validate;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

public class LogSendHandler implements Handler<RoutingContext> {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public LogSendHandler() {
    }

    @Override
    public void handle(RoutingContext context) {
        InetAddress ipAddress = Util.getIpAddressFromRequest(context.request());
        context.request().toWebSocket().onFailure(context::fail).onSuccess(socket -> handle(context, ipAddress, socket));
    }

    private void handle(RoutingContext context, InetAddress ipAddress, ServerWebSocket socket) {
        context.request().resume();
        try {
            socket.textMessageHandler(message -> {
                try {
                    LogSendRequest request = OBJECT_MAPPER.readValue(message, LogSendRequest.class);
                    validateLogSendRequest(request);
                    DashboardLogAppender.getGlobalOutputStream().writeBytes(request.getLog().getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    socket.close((short) 400, "Bad request");
                }
            });
        } catch (Exception e) {
            socket.close((short) 500, "Unable to process telemetry request");
        }
    }

    public void validateLogSendRequest(LogSendRequest request) {
        Validate.notNull(request, "request cannot be null");
    }
}
