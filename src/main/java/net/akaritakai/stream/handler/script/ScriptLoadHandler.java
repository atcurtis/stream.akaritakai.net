package net.akaritakai.stream.handler.script;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import org.apache.commons.lang3.Validate;
import net.akaritakai.stream.script.ScriptManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import static net.akaritakai.stream.config.GlobalNames.scriptManagerName;
import net.akaritakai.stream.models.quartz.request.ScriptLoadRequest;

public class ScriptLoadHandler extends AbstractBlockingHandler<ScriptLoadRequest> {

    public ScriptLoadHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ScriptLoadRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ScriptLoadRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getGroup(), "group cannot be null/empty");
        Validate.notEmpty(request.getName(), "name cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ScriptLoadRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScriptManagerMBean scripts = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
            return writeValue(scripts.loadTask(request.getName(), request.getGroup()));
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error loading script", response, ex));
    }
}
