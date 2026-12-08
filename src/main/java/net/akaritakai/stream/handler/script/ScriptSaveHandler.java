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
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.request.ScriptSaveRequest;

public class ScriptSaveHandler extends AbstractBlockingHandler<ScriptSaveRequest> {

    public ScriptSaveHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ScriptSaveRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ScriptSaveRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getGroup(), "group cannot be null/empty");
        Validate.notEmpty(request.getName(), "name cannot be null/empty");
        Validate.notNull(request.getCode(), "code cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ScriptSaveRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScriptManagerMBean scripts = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
            scripts.saveTask(TaskEntry.builder().group(request.getGroup()).name(request.getName()).code(request.getCode()).build());
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error saving script", response, ex));
    }
}
