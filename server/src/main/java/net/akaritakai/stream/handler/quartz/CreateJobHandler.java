package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.request.CreateJobRequest;
import net.akaritakai.stream.models.quartz.request.InterruptJobRequest;
import org.apache.commons.lang3.Validate;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.Scheduler;

public class CreateJobHandler extends AbstractHandler<CreateJobRequest> {

    private final Scheduler _scheduler;

    public CreateJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(CreateJobRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(CreateJobRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, CreateJobRequest request, HttpServerResponse response) {
        try {
            _scheduler.addJob(request.toJobBuilder().build(),
                    request.isShouldReplace(), request.isStoreNonDurableWhileAwaitingScheduling());
           handleSuccess("OK", "text/plain", response);
            } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
