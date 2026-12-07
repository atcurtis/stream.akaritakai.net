package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.request.ResetTriggerRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.Scheduler;

public class ResetJobHandler extends AbstractHandler<ResetTriggerRequest> {

    private final Scheduler _scheduler;

    public ResetJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(ResetTriggerRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(ResetTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ResetTriggerRequest request, HttpServerResponse response) {
        try {
            _scheduler.resetTriggerFromErrorState(request.getTriggerKey().toTriggerKey());
           handleSuccess("OK", "text/plain", response);
            } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
