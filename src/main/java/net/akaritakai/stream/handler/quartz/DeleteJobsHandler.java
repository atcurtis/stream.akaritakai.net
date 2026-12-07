package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.DeleteJobRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.Scheduler;

import java.util.stream.Collectors;

public class DeleteJobsHandler extends AbstractHandler<DeleteJobRequest> {

    private final Scheduler _scheduler;

    public DeleteJobsHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(DeleteJobRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(DeleteJobRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, DeleteJobRequest request, HttpServerResponse response) {
        String result = "FAULURE";
        try {
            if (_scheduler.deleteJobs(request.getJobKeys().stream()
                    .map(KeyEntry::toJobKey)
                    .collect(Collectors.toList()))) {
                result = "OK"
;            }
           handleSuccess(result, "text/plain", response);
            } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
