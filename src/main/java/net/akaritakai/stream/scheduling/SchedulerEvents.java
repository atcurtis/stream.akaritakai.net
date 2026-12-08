package net.akaritakai.stream.scheduling;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.EverythingMatcher;
import org.quartz.listeners.JobListenerSupport;
import org.quartz.listeners.SchedulerListenerSupport;
import org.quartz.listeners.TriggerListenerSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;

/**
 * Tells subscribers, such as open dashboards, when the scheduler's jobs or triggers change or a job runs,
 * so they can refresh instead of polling. Each event is one line of JSON: {"event":"triggerFired","key":"g.n"},
 * where the event is the Quartz listener method's name and the key the job's or trigger's group and name
 * (a group alone for group-wide events; none for scheduler-wide ones).
 *
 * <p>Some events are reported from inside Quartz's database transaction, so subscribers must not block.
 */
public final class SchedulerEvents {
    private static final Logger LOG = LoggerFactory.getLogger(SchedulerEvents.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The events of the server's scheduler, as the dashboard sees them. */
    public static final SchedulerEvents GLOBAL = new SchedulerEvents("dashboardEvents");

    private final String name;
    private final Set<Subscription> subscribers = new CopyOnWriteArraySet<>();

    private final SchedulerListenerSupport schedulerListener = new SchedulerListenerSupport() {
        @Override public void jobScheduled(Trigger trigger) { publish("jobScheduled", key(trigger.getKey())); }
        @Override public void jobUnscheduled(TriggerKey key) { publish("jobUnscheduled", key(key)); }
        @Override public void triggerFinalized(Trigger trigger) { publish("triggerFinalized", key(trigger.getKey())); }
        @Override public void triggerPaused(TriggerKey key) { publish("triggerPaused", key(key)); }
        @Override public void triggersPaused(String group) { publish("triggersPaused", group); }
        @Override public void triggerResumed(TriggerKey key) { publish("triggerResumed", key(key)); }
        @Override public void triggersResumed(String group) { publish("triggersResumed", group); }
        @Override public void jobAdded(JobDetail job) { publish("jobAdded", key(job.getKey())); }
        @Override public void jobDeleted(JobKey key) { publish("jobDeleted", key(key)); }
        @Override public void jobPaused(JobKey key) { publish("jobPaused", key(key)); }
        @Override public void jobsPaused(String group) { publish("jobsPaused", group); }
        @Override public void jobResumed(JobKey key) { publish("jobResumed", key(key)); }
        @Override public void jobsResumed(String group) { publish("jobsResumed", group); }
        @Override public void schedulerInStandbyMode() { publish("schedulerInStandbyMode", null); }
        @Override public void schedulerStarted() { publish("schedulerStarted", null); }
        @Override public void schedulingDataCleared() { publish("schedulingDataCleared", null); }
    };

    private final TriggerListenerSupport triggerListener = new TriggerListenerSupport() {
        @Override
        public String getName() {
            return name + "-triggers";
        }

        @Override
        public void triggerFired(Trigger trigger, JobExecutionContext context) {
            publish("triggerFired", key(trigger.getKey()));
        }

        @Override
        public void triggerMisfired(Trigger trigger) {
            publish("triggerMisfired", key(trigger.getKey()));
        }

        @Override
        public void triggerComplete(Trigger trigger, JobExecutionContext context,
                                    Trigger.CompletedExecutionInstruction instruction) {
            publish("triggerComplete", key(trigger.getKey()));
        }
    };

    private final JobListenerSupport jobListener = new JobListenerSupport() {
        @Override
        public String getName() {
            return name + "-jobs";
        }

        @Override
        public void jobToBeExecuted(JobExecutionContext context) {
            publish("jobToBeExecuted", key(context.getJobDetail().getKey()));
        }

        @Override
        public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
            publish("jobWasExecuted", key(context.getJobDetail().getKey()));
        }
    };

    /** @param name distinguishes this instance's listeners from others on the same scheduler */
    public SchedulerEvents(String name) {
        this.name = name;
    }

    public void attach(Scheduler scheduler) throws SchedulerException {
        scheduler.getListenerManager().addSchedulerListener(schedulerListener);
        scheduler.getListenerManager().addTriggerListener(triggerListener, EverythingMatcher.allTriggers());
        scheduler.getListenerManager().addJobListener(jobListener, EverythingMatcher.allJobs());
    }

    public void detach(Scheduler scheduler) throws SchedulerException {
        scheduler.getListenerManager().removeSchedulerListener(schedulerListener);
        scheduler.getListenerManager().removeTriggerListener(triggerListener.getName());
        scheduler.getListenerManager().removeJobListener(jobListener.getName());
    }

    /**
     * Delivers each event line to {@code subscriber} until the returned action is run. The subscriber is
     * called on Quartz's threads and must hand the line off rather than block.
     */
    public Runnable subscribe(Consumer<String> subscriber) {
        Subscription subscription = new Subscription(subscriber);
        subscribers.add(subscription);
        return () -> subscribers.remove(subscription);
    }

    /** How many subscribers are listening now. */
    public int subscriberCount() {
        return subscribers.size();
    }

    private void publish(String event, String key) {
        if (subscribers.isEmpty()) {
            return;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("event", event);
        if (key != null) {
            fields.put("key", key);
        }
        String line;
        try {
            line = MAPPER.writeValueAsString(fields);
        } catch (JsonProcessingException e) {
            LOG.warn("Unable to encode scheduler event {}", event, e);
            return;
        }
        for (Subscription subscription : subscribers) {
            try {
                subscription.subscriber.accept(line);
            } catch (RuntimeException e) {
                LOG.debug("Scheduler event subscriber failed", e);
            }
        }
    }

    private static String key(TriggerKey key) {
        return key.getGroup() + "." + key.getName();
    }

    private static String key(JobKey key) {
        return key.getGroup() + "." + key.getName();
    }

    /** One subscribe call; a wrapper, so the same consumer can be subscribed twice. */
    private static final class Subscription {
        final Consumer<String> subscriber;

        Subscription(Consumer<String> subscriber) {
            this.subscriber = subscriber;
        }
    }
}
