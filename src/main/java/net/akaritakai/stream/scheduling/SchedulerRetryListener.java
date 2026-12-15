package net.akaritakai.stream.scheduling;

import org.quartz.*;
import org.quartz.listeners.JobListenerSupport;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

/**
 * Retries a failed job: when a run fails and its job data has {@value #RETRY_COUNT_KEY} = N, a one-off trigger
 * (group "RETRY") runs it again, up to N times.
 * <ul>
 *   <li>{@value #RETRY_DELAY_KEY}: milliseconds to wait before each retry, kept between 500 (half a second) and
 *   300000 (5 minutes); {@value #DEFAULT_RETRY_SECONDS} seconds when it is missing or not a number.</li>
 *   <li>{@value #CURRENT_RETRY_KEY}: set on each retry trigger to the retries left, counting that retry.
 *   {@link #jobToBeExecuted} counts it down as the retry starts, so during the run it holds the retries left
 *   after it, which {@link #jobWasExecuted} reads. An unreadable value counts as 0: the run goes ahead, but it
 *   won't be retried again.</li>
 * </ul>
 * A job that never ran because a {@code ${...}} reference in its parameters couldn't be expanded isn't retried.
 * Both counts and the delay are read after the job's ${...} parameters are expanded, so they may come from
 * variables, e.g. {@code ${localStorage:retryDelay}}. A retry starts from the failed trigger's own, unexpanded
 * job data, so it reads variables afresh. Job data values are Strings (the job store uses properties), so the
 * counts are stored as text.
 */
public class SchedulerRetryListener extends JobListenerSupport {

    public static final String RETRY_COUNT_KEY = "SchedulerRetryCount";
    public static final String RETRY_DELAY_KEY = "SchedulerRetryDelay";
    private static final String CURRENT_RETRY_KEY = "SchedulerCurrentRetriesRemaining";
    private static final long DEFAULT_RETRY_SECONDS = 5;

    /**
     * <p>
     * Get the name of the <code>JobListener</code>.
     * </p>
     */
    @Override
    public String getName() {
        return "SchedulerRetryListener";
    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
        JobDataMap dataMap = context.getMergedJobDataMap();
        if (dataMap.containsKey(CURRENT_RETRY_KEY)) {
            try {
                int remaining = dataMap.getIntegerFromString(CURRENT_RETRY_KEY);
                dataMap.put(CURRENT_RETRY_KEY, String.valueOf(--remaining));
                getLog().info("Job {} is being retried; {} retries remain after this execution",
                        context.getJobDetail().getKey(), remaining);
            } catch (RuntimeException ex) {
                getLog().warn("Job {} retry count unparseable. Assuming this is last retry",
                        context.getJobDetail().getKey());
                dataMap.put(CURRENT_RETRY_KEY, "0");
            }
        }
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
        JobDataMap dataMap = context.getMergedJobDataMap();

        if (jobException == null || !dataMap.containsKey(RETRY_COUNT_KEY)) {
            return;
        }
        if (jobException instanceof JobParametersException) {
            getLog().warn("Job {} didn't run, so it won't be retried: {}",
                    context.getJobDetail().getKey(), jobException.getMessage());
            return;
        }

        if (jobException instanceof JobInterruptedException) {
            getLog().info("Job {} was interrupted, so it won't be retried", context.getJobDetail().getKey());
            return;
        }

        Integer maxRetryCount = parseCount(dataMap, RETRY_COUNT_KEY, context);
        if (maxRetryCount == null || maxRetryCount < 1) {
            return;
        }

        // Retries still allowed after this run: the count on a retry trigger, else (the first run) the maximum.
        Integer remaining = dataMap.containsKey(CURRENT_RETRY_KEY)
                ? parseCount(dataMap, CURRENT_RETRY_KEY, context) : maxRetryCount;
        if (remaining == null) {
            return;
        }
        remaining = Math.min(remaining, maxRetryCount);

        if (remaining <= 0) {
            getLog().error("No retries remaining for Job {}",
                    context.getJobDetail().getKey());
            return;
        }

        Date nextRunTime;
        try {
            // The delay is in milliseconds; only allow range from 0.5 seconds to 5 minutes.
            int millis = Math.clamp(dataMap.getIntFromString(RETRY_DELAY_KEY), 500, 300_000);
            nextRunTime = Date.from(Instant.now().plus(millis, ChronoUnit.MILLIS));
        } catch (RuntimeException ex) {
            nextRunTime = Date.from(Instant.now().plus(DEFAULT_RETRY_SECONDS, ChronoUnit.SECONDS));
        }

        // Start from the trigger's own job data, not the merged map: that holds this run's expanded ${...} values,
        // and the job's own data is merged in again when the retry runs.
        JobDataMap nextDataMap = new JobDataMap(context.getTrigger().getJobDataMap());
        nextDataMap.put(CURRENT_RETRY_KEY, String.valueOf(remaining));

        Trigger retryTrigger = TriggerBuilder.newTrigger()
                .withIdentity("retry-" + context.getFireInstanceId(), "RETRY")
                .forJob(context.getJobDetail().getKey())
                .usingJobData(nextDataMap)
                .startAt(nextRunTime)
                .build();

        try {
            context.getScheduler().scheduleJob(retryTrigger);
        } catch (SchedulerException ex) {
            getLog().error("Failed to schedule retry for Job {} which has {} retries remaining",
                    context.getJobDetail().getKey(), remaining, ex);
        }
    }

    /** The whole-number value of key, or null (logged) when it isn't one. */
    private Integer parseCount(JobDataMap dataMap, String key, JobExecutionContext context) {
        String text = dataMap.getString(key);
        try {
            return Integer.valueOf(text.trim());
        } catch (RuntimeException e) {
            getLog().warn("Job {}: {} is not a whole number ({}); not retrying",
                    context.getJobDetail().getKey(), key, text);
            return null;
        }
    }
}
