package net.akaritakai.stream.scheduling;

import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.quartz.JobDataMap;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.quartz.impl.triggers.SimpleTriggerImpl;
import org.quartz.spi.OperableTrigger;

/**
 * Edits a trigger in place, keeping its name, group and job. Quartz's rescheduleJob would also resume a paused
 * trigger, so a trigger that was paused is paused again.
 */
public final class TriggerUpdates {
    private TriggerUpdates() {
    }

    /** Replaces the trigger with replacement's key by replacement (a new schedule too); its next fire time. */
    public static Instant replace(Scheduler scheduler, Trigger replacement) throws SchedulerException {
        existing(scheduler, replacement.getKey(), replacement.getJobKey());
        return reschedule(scheduler, replacement.getKey(), replacement);
    }

    /**
     * Gives the trigger a new description and job data on the schedule it has, whatever kind it is: it next fires
     * when it would have, as many more times as it would have. Its next fire time.
     */
    public static Instant replaceData(Scheduler scheduler, TriggerKey key, JobKey jobKey, String description,
                                      Map<String, String> jobDataMap) throws SchedulerException {
        Trigger existing = existing(scheduler, key, jobKey);
        OperableTrigger copy = (OperableTrigger) ((OperableTrigger) existing).clone();
        copy.setDescription(description);
        copy.setJobDataMap(jobDataMap == null ? new JobDataMap() : new JobDataMap(jobDataMap));
        Date next = existing.getNextFireTime();
        if (next != null) {
            // rescheduleJob works out the first fire time from the start time again.
            copy.setStartTime(next);
            if (copy instanceof SimpleTriggerImpl simple) {
                if (simple.getRepeatCount() > 0) {
                    simple.setRepeatCount(Math.max(0, simple.getRepeatCount() - simple.getTimesTriggered()));
                }
                simple.setTimesTriggered(0);
            }
        }
        return reschedule(scheduler, key, copy);
    }

    private static Trigger existing(Scheduler scheduler, TriggerKey key, JobKey jobKey) throws SchedulerException {
        Trigger existing = scheduler.getTrigger(key);
        if (existing == null) {
            throw new IllegalArgumentException("No trigger " + key);
        }
        if (!existing.getJobKey().equals(jobKey)) {
            throw new IllegalArgumentException("A trigger's job can't be changed: " + key + " runs "
                    + existing.getJobKey() + ". Delete it and create a new trigger for " + jobKey + ".");
        }
        return existing;
    }

    private static Instant reschedule(Scheduler scheduler, TriggerKey key, Trigger replacement)
            throws SchedulerException {
        boolean paused = scheduler.getTriggerState(key) == Trigger.TriggerState.PAUSED;
        Date next = scheduler.rescheduleJob(key, replacement);
        if (paused) {
            scheduler.pauseTrigger(key);
        }
        return next == null ? null : next.toInstant();
    }
}
