package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import org.apache.commons.lang3.Validate;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;
import net.akaritakai.stream.models.quartz.request.ResumeJobRequest;

public class ResumeJobHandler extends AbstractBlockingHandler<ResumeJobRequest> {

    public ResumeJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ResumeJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ResumeJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getJobKeys(), "jobKeys cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ResumeJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.resumeJobs(request.getJobKeys());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error resuming jobs", response, ex));
    }
}
