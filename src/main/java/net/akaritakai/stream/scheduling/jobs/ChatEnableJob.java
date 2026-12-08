package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.chat.ChatManagerMBean;
import org.quartz.JobExecutionContext;

public class ChatEnableJob extends AbstractChatJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Turns chat on. No job parameters.";

    @Override
    protected void execute1(JobExecutionContext context, ChatManagerMBean chatManager) throws Exception {
        chatManager.enableChat();
    }
}
