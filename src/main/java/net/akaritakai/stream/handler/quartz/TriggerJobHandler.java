package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.TriggerJobRequest;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class TriggerJobHandler extends AbstractBlockingHandler<TriggerJobRequest> {

    public TriggerJobHandler(Vertx vertx, CheckAuth checkAuth) {
        super(TriggerJobRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(TriggerJobRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getJobKey(), "jobKey cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, TriggerJobRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            manager.triggerJob(request.getJobKey(), request.getJobDataMap());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error triggering job", response, ex));
    }
}
