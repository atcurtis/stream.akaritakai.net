package net.akaritakai.stream.handler.chat;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import javax.management.ObjectName;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.models.chat.request.ChatDeleteEmojiRequest;
import org.apache.commons.lang3.Validate;

/**
 * Handles "POST /chat/emoji/delete": removes a custom emoji. Replies 200 when it was removed, 404 when there was
 * no custom emoji by that name.
 */
public class ChatDeleteEmojiHandler extends AbstractChatHandler<ChatDeleteEmojiRequest> {

    public ChatDeleteEmojiHandler(ObjectName chat, Vertx vertx, CheckAuth checkAuth) {
        super(ChatDeleteEmojiRequest.class, chat, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(ChatDeleteEmojiRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notEmpty(request.getKey(), "key cannot be null/empty");
        Validate.notEmpty(request.getName(), "name cannot be null/empty");
        Validate.isTrue(request.getName().startsWith(":"), "name should start with colon");
        Validate.isTrue(request.getName().endsWith(":"), "name should end with colon");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ChatDeleteEmojiRequest request,
                                    HttpServerResponse response) {
        String name = request.getName();
        executeBlocking(() -> chatManager().removeCustomEmoji(name))
                .onSuccess(removed -> {
                    if (removed) {
                        handleSuccess("Deleted " + name, TEXT_PLAIN, response);
                    } else {
                        handleResponse(404, "No custom emoji " + name, TEXT_PLAIN, response);
                    }
                })
                .onFailure(ex -> handleFailure("Emoji cannot be deleted.", response, ex));
    }
}
