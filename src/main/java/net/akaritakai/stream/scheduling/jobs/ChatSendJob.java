package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

public class ChatSendJob extends AbstractChatJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Posts a chat message. Parameters (all required): ChatMessageType, TEXT or EMOJI;"
            + " nickname, the sender's name; message, the text to send.";

    @Override
    protected void execute1(JobExecutionContext context, ChatManagerMBean chatManager) throws JobExecutionException {
        ChatSendRequest request = ChatSendRequest.builder()
                .messageType(ChatMessageType.valueOf(context.get(ChatMessageType.class.getSimpleName()).toString()))
                .nickname(context.get("nickname").toString())
                .message(context.get("message").toString())
                .source(Util.ANY)
                .build();
        chatManager.sendMessage(request);
    }
}
