package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.commands.ExecuteRequest;
import net.akaritakai.stream.models.quartz.response.ExecuteResponse;
import net.akaritakai.stream.script.ScriptManagerMBean;
import net.akaritakai.stream.script.ScriptRunner;
import net.akaritakai.stream.scheduling.Utils;
import org.apache.commons.lang3.Validate;

import java.time.Duration;
import java.util.Collections;

import static net.akaritakai.stream.config.GlobalNames.scriptManagerName;

public class ExecuteHandler extends AbstractHandler<ExecuteRequest> {

    private final ScriptRunner runner;
    private final ScriptManagerMBean scripts;

    public ExecuteHandler(Vertx vertx, CheckAuth checkAuth) {
        this(vertx, checkAuth, Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class));
    }

    ExecuteHandler(Vertx vertx, CheckAuth checkAuth, ScriptManagerMBean scripts) {
        super(ExecuteRequest.class, checkAuth);
        this.runner = new ScriptRunner(vertx);
        this.scripts = scripts;
    }

    @Override
    protected void validateRequest(ExecuteRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getKey(), "request key cannot be null");
        Validate.isTrue(request.getTimeoutMs() == null || request.getTimeoutMs() > 0, "timeoutMs must be positive");
        LOG.debug("Execute request: {}", request);
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ExecuteRequest request, HttpServerResponse response) {
        Duration timeout = request.getTimeoutMs() == null ? null : Duration.ofMillis(request.getTimeoutMs());
        runner.run(() -> scripts.executeTask(request.getTask(), Collections.emptyMap()), timeout)
                .map(result -> writeValue(ExecuteResponse.builder().result(result).build()))
                .onSuccess(result -> handleSuccess(result, "text/json", response))
                .onFailure(ex -> handleFailure("Failure executing script", response, ex));
    }
}
