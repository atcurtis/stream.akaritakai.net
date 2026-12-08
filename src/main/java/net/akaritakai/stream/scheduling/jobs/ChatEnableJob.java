package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.chat.ChatManagerMBean;
import org.quartz.InterruptableJob;
import org.quartz.JobExecutionContext;

import javax.management.Notification;
import javax.management.NotificationListener;
import java.util.concurrent.CountDownLatch;

/**
 * Turns chat on, then runs until chat is turned off, like {@link StreamPlayJob} runs while its media plays.
 * Interrupting the job turns chat off.
 */
public class ChatEnableJob extends AbstractChatJob implements InterruptableJob, NotificationListener {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Turns chat on, then runs until chat is turned off."
            + " Interrupting the job turns chat off. No job parameters.";

    /** Quartz makes a new job instance for every run, so this is per run. */
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile boolean interrupted;

    @Override
    public void interrupt() {
        interrupted = true;
        finished.countDown();
    }

    @Override
    public void handleNotification(Notification notification, Object handback) {
        if ("disableChat".equals(notification.getMessage())) {
            finished.countDown();
        }
    }

    @Override
    protected void execute1(JobExecutionContext context, ChatManagerMBean chatManager) throws Exception {
        // Listen before turning chat on, so a quick turn-off isn't missed.
        chatManager.addNotificationListener(this, null, null);
        try {
            chatManager.enableChat();
            if (!chatManager.isEnabled()) {
                return; // already turned off again
            }
            finished.await();
            if (interrupted && chatManager.isEnabled()) {
                chatManager.disableChat();
            }
        } finally {
            chatManager.removeNotificationListener(this);
        }
    }
}
