package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.request.TriggerJobRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.JobDataMap;
import org.quartz.Scheduler;

public class TriggerJobHandler extends AbstractHandler<TriggerJobRequest> {

    private final Scheduler _scheduler;

    public TriggerJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(TriggerJobRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(TriggerJobRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, TriggerJobRequest request, HttpServerResponse response) {
        try {
            if (request.getJobDataMap() == null || request.getJobDataMap().isEmpty()) {
                _scheduler.triggerJob(request.getJobKey().toJobKey());
            } else {
                _scheduler.triggerJob(request.getJobKey().toJobKey(), new JobDataMap(request.getJobDataMap()));
            }
           handleSuccess("OK", "text/plain", response);
        } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
