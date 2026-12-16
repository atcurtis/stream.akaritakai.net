package net.akaritakai.stream.chat.command;

import net.akaritakai.stream.chat.ChatCommand;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.chat.ChatMessage;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.ChatTarget;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;

import java.util.HashSet;
import java.util.Set;

public class Msg implements ChatCommand {
    @Override
    public String command() {
        return "/msg";
    }

    @Override
    public ChatMessage execute(ChatSendRequest request, String args, Response response) {
        String[] target = args.strip().split("\\s+", 2);
        if (target.length < 2) {
            return response.send(ChatSendRequest.builder()
                            .messageType(ChatMessageType.TEXT)
                            .message("Usage: /msg nick message")
                            .nickname("\uD83E\uDD16")
                            .source(Util.ANY)
                            .build(),
                    toSender(request));
        }

        // Found now, because somebody else may have the nick by the time the message is read
        String recipient = response.holder(target[0]);
        if (recipient == null) {
            return response.send(ChatSendRequest.builder()
                            .messageType(ChatMessageType.TEXT)
                            // No nick has a colon, and an :emote: would be shown as one
                            .message("Nobody is using the nick " + target[0].replace(":", ""))
                            .nickname("\uD83E\uDD16")
                            .source(Util.ANY)
                            .build(),
                    toSender(request));
        }

        Set<String> clients = new HashSet<>();
        clients.add(recipient);
        if (request.getClientId() != null) { // the API and jobs have none
            clients.add(request.getClientId());
        }
        return response.send(ChatSendRequest.builder()
                        .messageType(ChatMessageType.TEXT)
                        .message(target[1])
                        .nickname(request.getNickname() + "\u2794" + target[0])
                        .source(request.getSource())
                        .clientId(request.getClientId())
                        .build(),
                ChatTarget.builder()
                        .clients(clients)
                        .build());
    }

    /** A reply for the sender alone. Nobody sees it if the command came from the API or a job. */
    private static ChatTarget toSender(ChatSendRequest request) {
        return request.getUuid() != null
                ? ChatTarget.builder().uuid(request.getUuid()).build()
                : ChatTarget.builder().clients(Set.of()).build();
    }
}
