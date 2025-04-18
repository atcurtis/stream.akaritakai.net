package net.akaritakai.stream.scheduling;

import io.vertx.core.json.JsonObject;

import java.sql.SQLException;
import java.util.Map;

public interface StateStoreMBean extends Map<String, Object> {
    Map<String, Object> metadata() throws SQLException, Exception, Throwable;
}
