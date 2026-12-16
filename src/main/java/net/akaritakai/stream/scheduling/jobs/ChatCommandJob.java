package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.Objects;
import java.util.Optional;

public class ChatCommandJob extends AbstractChatJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Runs a chat command. Parameters: command, the command to run,"
            + " starting with / (e.g. /fortune); nickname, the sender's name (optional; \uD83E\uDDDE if blank).";

    @Override
    protected void execute1(JobExecutionContext context, ChatManagerMBean chatManager) throws JobExecutionException {
        chatManager.sendCommand(buildRequest(context.getMergedJobDataMap()));
    }

    /** The request the job data describes; it was read from context.get, which never sees the job data. */
    public static ChatSendRequest buildRequest(JobDataMap data) {
        return ChatSendRequest.builder()
                .messageType(ChatMessageType.TEXT)
                .nickname(Optional.ofNullable(data.getString("nickname")).filter(s -> !s.isBlank()).orElse("🧞"))
                .message(Objects.requireNonNull(data.getString("command"), "command is required"))
                .source(Util.ANY)
                .build();
    }
}
