package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.models.quartz.HistoryEntry;
import net.akaritakai.stream.models.quartz.JobEntry;
import net.akaritakai.stream.models.quartz.JobExecution;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.TriggerEntry;
import net.akaritakai.stream.models.quartz.response.StatusResponse;
import org.quartz.*;

import javax.management.NotificationEmitter;
import javax.management.ObjectName;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface ScheduleManagerMBean extends NotificationEmitter {
    SchedulerAttribute<ObjectName> KEY = SchedulerAttribute.instanceOf(ScheduleManagerMBean.class.getName(), ObjectName.class);

    void triggerIfExists(String message, String chat, Map<String, String> jobDataMap);
    void triggerIfExists(String message, String chat);
    void triggerIfExists(String message);

    /** Fires the trigger for an event, if there is one; see {@link EventTriggers}. */
    void fireAutoEvent(String event, Map<String, String> details);

    StatusResponse getMetaData() throws SchedulerException;

    boolean isInStandbyMode() throws SchedulerException;

    void standby() throws SchedulerException;

    void pauseAll() throws SchedulerException;

    void resumeAll() throws SchedulerException;

    Set<KeyEntry> getJobKeys(String groupPrefix) throws SchedulerException;

    JobEntry getJobDetail(KeyEntry jobKey) throws SchedulerException;

    Set<KeyEntry> getTriggerKeys(String groupPrefix) throws SchedulerException;

    TriggerEntry getTrigger(KeyEntry triggerKey) throws SchedulerException;

    List<JobExecution> getCurrentlyExecutingJobs() throws SchedulerException;

    void addJob(JobDetail jobDetail, boolean replace, boolean storeNonDurableWhileAwaitingScheduling) throws SchedulerException;

    boolean deleteJobs(Set<KeyEntry> jobKeys) throws SchedulerException;

    boolean interrupt(KeyEntry jobKey) throws SchedulerException;

    void pauseJobs(Set<KeyEntry> jobKeys) throws SchedulerException;

    void resumeJobs(Set<KeyEntry> jobKeys) throws SchedulerException;

    void pauseTriggers(Set<KeyEntry> triggerKeys) throws SchedulerException;

    void resumeTriggers(Set<KeyEntry> triggerKeys) throws SchedulerException;

    boolean unscheduleJobs(Set<KeyEntry> triggerKeys) throws SchedulerException;

    void resetTriggerFromErrorState(KeyEntry triggerKey) throws SchedulerException;

    void triggerJob(KeyEntry jobKey, Map<String, String> jobDataMap) throws SchedulerException;

    Instant scheduleJob(Trigger trigger) throws SchedulerException;

    /** Replaces the existing trigger with trigger's key, keeping it paused if it was; its next fire time. */
    Instant rescheduleTrigger(Trigger trigger) throws SchedulerException;

    /** Gives a trigger a new description and job data, keeping its schedule and paused state; its next fire time. */
    Instant updateTriggerData(KeyEntry triggerKey, KeyEntry jobKey, String description, Map<String, String> jobDataMap)
            throws SchedulerException;

    /** Trigger history, newest first. */
    List<HistoryEntry> getHistory(int limit) throws SQLException;
}
