package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import org.apache.commons.lang3.Validate;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;
import net.akaritakai.stream.models.quartz.request.PauseTriggerRequest;

public class PauseTriggerHandler extends AbstractBlockingHandler<PauseTriggerRequest> {

    public PauseTriggerHandler(Vertx vertx, CheckAuth checkAuth) {
        super(PauseTriggerRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(PauseTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getTriggerKeys(), "triggerKeys cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, PauseTriggerRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.pauseTriggers(request.getTriggerKeys());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error pausing triggers", response, ex));
    }
}
