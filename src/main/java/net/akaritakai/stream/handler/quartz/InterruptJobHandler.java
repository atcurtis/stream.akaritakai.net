package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.request.InterruptJobRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.Scheduler;

public class InterruptJobHandler extends AbstractHandler<InterruptJobRequest> {

    private final Scheduler _scheduler;

    public InterruptJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(InterruptJobRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(InterruptJobRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, InterruptJobRequest request, HttpServerResponse response) {
        try {
            _scheduler.interrupt(request.getJobKey().toJobKey());
           handleSuccess("OK", "text/plain", response);
            } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
