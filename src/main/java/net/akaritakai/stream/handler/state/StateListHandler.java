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
import net.akaritakai.stream.models.quartz.VariableEntry;
import net.akaritakai.stream.models.quartz.request.StateListRequest;
import net.akaritakai.stream.models.quartz.response.StateListResponse;
import java.util.List;

public class StateListHandler extends AbstractBlockingHandler<StateListRequest> {

    public StateListHandler(Vertx vertx, CheckAuth checkAuth) {
        super(StateListRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(StateListRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, StateListRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            StateStoreMBean state = Utils.beanProxy(stateStoreName, StateStoreMBean.class);
            List<VariableEntry> list = VariableCodec.describeAll(state.entrySet());
            return writeValue(StateListResponse.builder().variables(list).build());
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error listing variables", response, ex));
    }
}
