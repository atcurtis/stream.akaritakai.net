package net.akaritakai.stream.chat.command;

import net.akaritakai.stream.chat.ChatCommand;
import net.akaritakai.stream.chat.FortuneStoreMBean;
import net.akaritakai.stream.models.chat.ChatMessage;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.ChatTarget;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.scheduling.Utils;

import java.util.List;

import static net.akaritakai.stream.config.GlobalNames.fortuneStoreName;

public class Fortune implements ChatCommand {
    @Override
    public String command() {
        return "/fortune";
    }

    @Override
    public ChatMessage execute(ChatSendRequest request, String args, Response response) {
        FortuneStoreMBean fortuneStore = Utils.beanProxy(fortuneStoreName, FortuneStoreMBean.class);
        return reply(request, fortuneStore.randomFortune(), response);
    }

    static ChatMessage reply(ChatSendRequest request, List<String> fortune, Response response) {
        if (fortune.isEmpty()) {
            return response.send(ChatSendRequest.builder()
                            .messageType(ChatMessageType.TEXT)
                            .message("There are no fortunes to tell")
                            .nickname("\uD83E\uDDDE")
                            .source(request.getSource())
                            .build(),
                    ChatTarget.builder().uuid(request.getUuid()).build());
        }
        return response.send(ChatSendRequest.builder()
                        .messageType(ChatMessageType.TEXT)
                        .message(String.join("\n", fortune))
                        .nickname("\uD83E\uDDDE")
                        .source(request.getSource())
                        .build(),
                null);
    }
}
