package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.models.chat.request.ChatJoinRequest;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.models.chat.response.ChatStatusResponse;
import net.akaritakai.stream.scheduling.jobs.ChatEnableJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;
import org.quartz.impl.matchers.KeyMatcher;
import org.quartz.listeners.JobListenerSupport;

import javax.management.AttributeChangeNotification;
import javax.management.MBeanServer;
import javax.management.NotificationBroadcasterSupport;
import javax.management.ObjectName;
import javax.management.StandardEmitterMBean;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ChatEnableJobTest {
    /** The tests share the scheduler's chat manager setting, so they run one at a time. */
    private static final Object LOCK = new Object();

    /** Turns chat on and off and sends the same notifications as the real chat manager. */
    public static class FakeChat extends NotificationBroadcasterSupport implements ChatManagerMBean {
        private final AtomicBoolean enabled = new AtomicBoolean();
        private final AtomicLong sequence = new AtomicLong();

        @Override
        public void enableChat() {
            if (!enabled.compareAndSet(false, true)) {
                throw new IllegalStateException("Chat is already enabled");
            }
            sendNotification(new AttributeChangeNotification(this, sequence.getAndIncrement(),
                    System.currentTimeMillis(), "enableChat", "History", Object.class.getName(), null, "on"));
        }

        @Override
        public void disableChat() {
            if (!enabled.compareAndSet(true, false)) {
                throw new IllegalStateException("Chat is already disabled");
            }
            sendNotification(new AttributeChangeNotification(this, sequence.getAndIncrement(),
                    System.currentTimeMillis(), "disableChat", "History", Object.class.getName(), "on", null));
        }

        @Override public boolean isEnabled() { return enabled.get(); }
        @Override public void sendMessage(ChatSendRequest request) { }
        @Override public void sendCommand(ChatSendRequest request) { }
        @Override public void clearChat() { }
        @Override public ChatStatusResponse joinChat(ChatJoinRequest request) { return null; }
        @Override public List<String> listEmojis(String regexp, int limit) { return List.of(); }
        @Override public void setCustomEmoji(String token, String url) { }
        @Override public String getCustomEmoji(String token) { return null; }
        @Override public boolean removeCustomEmoji(String token) { return false; }
        @Override public long getPosition() { return 0; }
        @Override public Instant getEpoch() { return null; }
    }

    private interface Scenario {
        void run(Scheduler scheduler, JobKey jobKey, FakeChat chat, CompletableFuture<JobExecutionException> outcome)
                throws Exception;
    }

    private static void withRunningChatEnable(String id, Scenario scenario) throws Exception {
        synchronized (LOCK) {
            FakeChat chat = new FakeChat();
            ObjectName name = new ObjectName("net.akaritakai.stream.test:type=ChatManager,id=" + id);
            MBeanServer server = ManagementFactory.getPlatformMBeanServer();
            server.registerMBean(new StandardEmitterMBean(chat, ChatManagerMBean.class, chat), name);
            Scheduler scheduler = TestDatabase.scheduler();
            JobKey jobKey = JobKey.jobKey("ChatEnable-" + id, "test");
            String listener = "chatEnableRecorder-" + id;
            try {
                Utils.set(scheduler, ChatManagerMBean.KEY, name);
                CompletableFuture<JobExecutionException> outcome = new CompletableFuture<>();
                scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                    @Override
                    public String getName() {
                        return listener;
                    }

                    @Override
                    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                        outcome.complete(jobException);
                    }
                }, KeyMatcher.keyEquals(jobKey));
                scheduler.addJob(JobBuilder.newJob(ChatEnableJob.class).withIdentity(jobKey).storeDurably().build(), true);
                scheduler.start();
                scheduler.triggerJob(jobKey);

                long deadline = System.currentTimeMillis() + 10_000;
                while (!chat.isEnabled() && !outcome.isDone() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                assertTrue("job should turn chat on" + (outcome.isDone() ? "; it failed: " + outcome.join() : ""),
                        chat.isEnabled());
                scenario.run(scheduler, jobKey, chat, outcome);
            } finally {
                scheduler.interrupt(jobKey); // never leave a worker thread waiting
                scheduler.getListenerManager().removeJobListener(listener);
                server.unregisterMBean(name);
            }
        }
    }

    @Test
    public void runsUntilChatIsTurnedOff() throws Exception {
        withRunningChatEnable("untilOff", (scheduler, jobKey, chat, outcome) -> {
            assertThrows("job should still be running while chat is on", TimeoutException.class,
                    () -> outcome.get(300, TimeUnit.MILLISECONDS));

            chat.disableChat();

            assertNull("job should finish cleanly", outcome.get(10, TimeUnit.SECONDS));
        });
    }

    @Test
    public void interruptingItTurnsChatOff() throws Exception {
        withRunningChatEnable("interrupt", (scheduler, jobKey, chat, outcome) -> {
            assertTrue("job should be interruptible", scheduler.interrupt(jobKey));

            assertNull("job should finish cleanly", outcome.get(10, TimeUnit.SECONDS));
            assertFalse("interrupting should turn chat off", chat.isEnabled());
        });
    }
}
