package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.InterruptJobRequest;
import net.akaritakai.stream.models.quartz.request.PauseJobRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import java.util.Set;
import java.util.stream.Collectors;

public class PauseJobHandler extends AbstractHandler<PauseJobRequest> {

    private final Scheduler _scheduler;

    public PauseJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(PauseJobRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(PauseJobRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, PauseJobRequest request, HttpServerResponse response) {
        try {
            //TODO FIXME
            //Set<JobKey> keys = request.getJobKeys().stream().map(KeyEntry::toJobKey).collect(Collectors.toSet());
            //_scheduler.pauseJobs(k -> InterruptJobHandler);
            //_scheduler.pauseJobs(request.getJobKeys().stream().map(KeyEntry::toJobKey).collect(Collectors.toList()));
           handleSuccess("OK", "text/plain", response);
            } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
