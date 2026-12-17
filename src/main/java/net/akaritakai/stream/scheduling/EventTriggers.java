package net.akaritakai.stream.scheduling;

import org.quartz.JobDataMap;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;

/**
 * Triggers that fire when something happens on the server, rather than at a time. Each is an ordinary trigger in the
 * group AUTO, named after its event. The dashboard gives it a start time in the year 9999, so that it is kept and
 * never fires by itself.
 */
public final class EventTriggers {
    public static final String AUTO_GROUP = "AUTO";

    public static final String SERVER_START = "Server-Start";
    public static final String SERVER_SHUTDOWN = "Server-Shutdown";
    /** Followed by the stream's new status: Stream-ONLINE, Stream-PAUSE or Stream-OFFLINE. */
    public static final String STREAM_PREFIX = "Stream-";
    public static final String CHAT_ENABLE = "Chat-Enable";
    public static final String CHAT_DISABLE = "Chat-Disable";
    public static final String CHAT_CLEAR = "Chat-Clear";
    public static final String CHAT_MESSAGE = "Chat-Message";

    private static final Logger LOG = LoggerFactory.getLogger(EventTriggers.class);

    private EventTriggers() {
    }

    /**
     * Runs the job of the event's trigger, if there is one and it isn't paused, and keeps the trigger. The job gets
     * the event's details as job data, except where the trigger has its own value.
     */
    public static void fireAutoTrigger(Scheduler scheduler, String event, Map<String, String> details) {
        TriggerKey key = TriggerKey.triggerKey(event, AUTO_GROUP);
        try {
            Trigger trigger = scheduler.getTrigger(key);
            if (trigger == null || scheduler.getTriggerState(key) == Trigger.TriggerState.PAUSED) {
                return;
            }
            JobDataMap data = new JobDataMap();
            details.forEach((name, value) -> {
                if (value != null) {
                    // Viewers write some of these, so a ${...} in them must not be filled in
                    data.put(name, JobParameters.escape(value));
                }
            });
            data.putAll(trigger.getJobDataMap());
            scheduler.scheduleJob(TriggerBuilder.newTrigger()
                    .withIdentity(event + "_" + UUID.randomUUID(), AUTO_GROUP)
                    .forJob(trigger.getJobKey())
                    .withDescription(trigger.getDescription())
                    .withPriority(trigger.getPriority())
                    .usingJobData(data)
                    .startNow()
                    .build());
        } catch (SchedulerException e) {
            LOG.warn("Failed to fire {}", key, e);
        }
    }
}
