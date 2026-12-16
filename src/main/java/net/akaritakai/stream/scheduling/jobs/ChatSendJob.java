package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.Objects;

public class ChatSendJob extends AbstractChatJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Posts a chat message. Parameters (all required): ChatMessageType, TEXT or EMOJI;"
            + " nickname, the sender's name; message, the text to send.";

    @Override
    protected void execute1(JobExecutionContext context, ChatManagerMBean chatManager) throws JobExecutionException {
        chatManager.sendMessage(buildRequest(context.getMergedJobDataMap()));
    }

    /** The request the job data describes; it was read from context.get, which never sees the job data. */
    public static ChatSendRequest buildRequest(JobDataMap data) {
        return ChatSendRequest.builder()
                .messageType(ChatMessageType.valueOf(Objects.requireNonNull(
                        data.getString(ChatMessageType.class.getSimpleName()), "ChatMessageType is required")))
                .nickname(Objects.requireNonNull(data.getString("nickname"), "nickname is required"))
                .message(Objects.requireNonNull(data.getString("message"), "message is required"))
                .source(Util.ANY)
                .build();
    }
}
