package net.akaritakai.stream.handler.stream;

import com.google.common.base.Throwables;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.apache.commons.lang3.Validate;

import static net.akaritakai.stream.config.GlobalNames.streamerName;

/**
 * Handles the "POST /stream/prefetch" command: seeds the proxy cache with a stream's opening segments.
 * Answers once the playlists are loaded; the segments are fetched in the background.
 */
public class PrefetchCommandHandler extends AbstractBlockingHandler<StreamPrefetchRequest> {

  public PrefetchCommandHandler(CheckAuth authCheck, Vertx vertx) {
    super(StreamPrefetchRequest.class, vertx, authCheck);
  }

  protected void validateRequest(StreamPrefetchRequest request) {
    Validate.notNull(request, "request cannot be null");
    Validate.notEmpty(request.getKey(), "key cannot be null/empty");
    Validate.notEmpty(request.getName(), "name cannot be null/empty");
    Validate.isTrue(request.getSeekTime() == null || !request.getSeekTime().isNegative(),
        "seek time cannot be negative");
  }

  protected void handleAuthorized(HttpServerRequest httpRequest, StreamPrefetchRequest request, HttpServerResponse response) {
    executeBlocking(() -> {
      Utils.beanProxy(streamerName, StreamerMBean.class).prefetchStream(request);
      return null;
    })
            .onSuccess(aVoid -> handleSuccess("Prefetching the stream", TEXT_PLAIN, response))
            .onFailure(ex -> handleResponse(404,
                    "Stream cannot be prefetched: " + Throwables.getRootCause(ex), TEXT_PLAIN, response));
  }
}
