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
import net.akaritakai.stream.models.quartz.request.ScriptDeleteRequest;
import java.util.NoSuchElementException;

public class ScriptDeleteHandler extends AbstractBlockingHandler<ScriptDeleteRequest> {

    public ScriptDeleteHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ScriptDeleteRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ScriptDeleteRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getGroup(), "group cannot be null/empty");
        Validate.notEmpty(request.getName(), "name cannot be null/empty");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ScriptDeleteRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScriptManagerMBean scripts = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
            if (!scripts.deleteTask(request.getName(), request.getGroup())) {
                throw new NoSuchElementException("No such script");
            }
            return "OK";
        })
                .onSuccess(result -> handleSuccess(result, "text/plain", response))
                .onFailure(ex -> handleFailure("Error deleting script", response, ex));
    }
}
