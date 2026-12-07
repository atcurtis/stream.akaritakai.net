package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.InterruptJobRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class InterruptJobHandler extends AbstractBlockingHandler<InterruptJobRequest> {

    public InterruptJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(InterruptJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(InterruptJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getJobKey(), "jobKey cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, InterruptJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            return manager.interrupt(request.getJobKey()) ? "OK" : "NOT RUNNING";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error interrupting job", response, ex));
    }
}
