package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.DeleteJobRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class DeleteJobsHandler extends AbstractBlockingHandler<DeleteJobRequest> {

    public DeleteJobsHandler(Vertx vertx, CheckAuth checkAuth) {
        super(DeleteJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(DeleteJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getJobKeys(), "jobKeys cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, DeleteJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            return manager.deleteJobs(request.getJobKeys()) ? "OK" : "FAILURE";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error deleting jobs", response, ex));
    }
}
