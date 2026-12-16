package net.akaritakai.stream.handler.quartz;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import java.time.Instant;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.quartz.request.CreateTriggerRequest;
import net.akaritakai.stream.models.quartz.response.CreateTriggerResponse;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;
import org.quartz.SchedulerException;

/**
 * Edits an existing trigger in place, from the same request /quartz/trigger/create takes. Its name, group and job
 * can't change. With a schedule, the trigger gets the new schedule; without one, it keeps its schedule and gets only
 * the new description and job data. A paused trigger stays paused.
 */
public class UpdateTriggerHandler extends AbstractBlockingHandler<CreateTriggerRequest> {

    public UpdateTriggerHandler(Vertx vertx, CheckAuth checkAuth) {
        super(CreateTriggerRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(CreateTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getTriggerKey(), "triggerKey cannot be null");
        Validate.notNull(request.getJobKey(), "jobKey cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, CreateTriggerRequest request,
                                    HttpServerResponse response) {
        executeBlocking(() -> writeValue(CreateTriggerResponse.builder()
                .triggerKey(request.getTriggerKey())
                .firstFireTime(update(Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class), request))
                .build()))
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error updating trigger", response, ex));
    }

    /** Applies the request through the schedule manager; the trigger's next fire time. */
    public static Instant update(ScheduleManagerMBean manager, CreateTriggerRequest request)
            throws SchedulerException {
        if (request.getSchedule() == null) {
            return manager.updateTriggerData(request.getTriggerKey(), request.getJobKey(), request.getDescription(),
                    request.getJobDataMap());
        }
        return manager.rescheduleTrigger(CreateTriggerHandler.buildTrigger(request));
    }
}
