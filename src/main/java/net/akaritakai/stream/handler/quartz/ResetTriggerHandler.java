package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.ResetTriggerRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class ResetTriggerHandler extends AbstractBlockingHandler<ResetTriggerRequest> {

    public ResetTriggerHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ResetTriggerRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ResetTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getTriggerKey(), "triggerKey cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ResetTriggerRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.resetTriggerFromErrorState(request.getTriggerKey());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error resetting trigger", response, ex));
    }
}
