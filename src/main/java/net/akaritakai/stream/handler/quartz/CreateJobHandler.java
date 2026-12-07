package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.CreateJobRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class CreateJobHandler extends AbstractBlockingHandler<CreateJobRequest> {

    public CreateJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(CreateJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(CreateJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getJobKey(), "jobKey cannot be null");
        Validate.notEmpty(request.getJobClass(), "jobClass cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, CreateJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.addJob(request.toJobBuilder().build(),
                    request.isShouldReplace(), request.isStoreNonDurableWhileAwaitingScheduling());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error creating job", response, ex));
    }
}
