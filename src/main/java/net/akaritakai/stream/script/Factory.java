package net.akaritakai.stream.script;

import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;

public final class Factory {
    Factory() {
    }

    public static TouchTimer touchTimer() {
        return new TouchTimer();
    }

    public static ChatSendRequest.ChatSendRequestBuilder builderChatSendRequest() {
        return ChatSendRequest.builder();
    }


}
