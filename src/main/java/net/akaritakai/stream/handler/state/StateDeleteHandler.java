package net.akaritakai.stream.handler.state;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import org.apache.commons.lang3.Validate;
import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import static net.akaritakai.stream.config.GlobalNames.stateStoreName;
import net.akaritakai.stream.models.quartz.request.StateDeleteRequest;

public class StateDeleteHandler extends AbstractBlockingHandler<StateDeleteRequest> {

    public StateDeleteHandler(Vertx vertx, CheckAuth checkAuth) {
        super(StateDeleteRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(StateDeleteRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notBlank(request.getName(), "name cannot be null/blank");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, StateDeleteRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            StateStoreMBean state = Utils.beanProxy(stateStoreName, StateStoreMBean.class);
            state.remove(request.getName());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error deleting variable", response, ex));
    }
}
