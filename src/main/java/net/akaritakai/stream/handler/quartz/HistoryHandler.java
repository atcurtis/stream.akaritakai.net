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
import net.akaritakai.stream.models.quartz.request.HistoryRequest;
import net.akaritakai.stream.models.quartz.response.HistoryResponse;

public class HistoryHandler extends AbstractBlockingHandler<HistoryRequest> {

    public HistoryHandler(Vertx vertx, CheckAuth checkAuth) {
        super(HistoryRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(HistoryRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.isTrue(request.getLimit() == null || (request.getLimit() > 0 && request.getLimit() <= 1000), "limit must be 1-1000");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, HistoryRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);
            int limit = request.getLimit() == null ? 100 : request.getLimit();
            return writeValue(HistoryResponse.builder().events(manager.getHistory(limit)).build());
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error reading trigger history", response, ex));
    }
}
