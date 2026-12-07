package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.PauseJobRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class PauseJobHandler extends AbstractBlockingHandler<PauseJobRequest> {

    public PauseJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(PauseJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(PauseJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getJobKeys(), "jobKeys cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, PauseJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.pauseJobs(request.getJobKeys());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error pausing jobs", response, ex));
    }
}
