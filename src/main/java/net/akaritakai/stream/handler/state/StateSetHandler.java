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
import net.akaritakai.stream.scheduling.VariableCodec;
import net.akaritakai.stream.models.quartz.request.StateSetRequest;

public class StateSetHandler extends AbstractBlockingHandler<StateSetRequest> {

    public StateSetHandler(Vertx vertx, CheckAuth checkAuth) {
        super(StateSetRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(StateSetRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notBlank(request.getName(), "name cannot be null/blank");
        Validate.notEmpty(request.getType(), "type cannot be null/empty");
        Validate.notNull(request.getValue(), "value cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, StateSetRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            Object value = VariableCodec.encode(request.getType(), request.getValue());
            StateStoreMBean state = Utils.beanProxy(stateStoreName, StateStoreMBean.class);
            state.put(request.getName(), value);
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error setting variable", response, ex));
    }
}
