package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.ExecutingJobsRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;
import net.akaritakai.stream.models.quartz.response.ExecutingJobsResponse;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class ExecutingJobHandler extends AbstractBlockingHandler<ExecutingJobsRequest> {

    public ExecutingJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ExecutingJobsRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ExecutingJobsRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ExecutingJobsRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            return writeValue(ExecutingJobsResponse.builder()
                    .jobs(manager.getCurrentlyExecutingJobs())
                    .build());
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error listing executing jobs", response, ex));
    }
}
