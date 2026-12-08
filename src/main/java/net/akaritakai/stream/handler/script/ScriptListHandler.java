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
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.ScriptListRequest;
import net.akaritakai.stream.models.quartz.response.ScriptListResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ScriptListHandler extends AbstractBlockingHandler<ScriptListRequest> {

    public ScriptListHandler(Vertx vertx, CheckAuth checkAuth) {
        super(ScriptListRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ScriptListRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ScriptListRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            ScriptManagerMBean scripts = Utils.beanProxy(scriptManagerName, ScriptManagerMBean.class);
            List<KeyEntry> list = new ArrayList<>();
            for (String group : scripts.getAllTaskGroups()) {
                for (String name : scripts.getAllTaskNames(group)) {
                    list.add(KeyEntry.builder().group(group).name(name).build());
                }
            }
            list.sort(Comparator.comparing(KeyEntry::getGroup, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(KeyEntry::getName));
            return writeValue(ScriptListResponse.builder().scripts(list).build());
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error listing scripts", response, ex));
    }
}
