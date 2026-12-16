package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.config.GlobalNames;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

import java.io.File;

/**
 * One scheduler for the whole test JVM, on a temporary SQLite file. Quartz registers the data source
 * globally as "myDS", which the stores also use, so tests must share it and use unique names.
 */
public final class TestDatabase {
    private static Scheduler scheduler;

    private TestDatabase() {
    }

    public static synchronized Scheduler scheduler() throws Exception {
        if (scheduler == null) {
            File file = File.createTempFile("stream-test-", ".db");
            file.deleteOnExit();
            scheduler = ScheduleManager.createFactory(GlobalNames.jdbcUrl(file.getAbsolutePath()), "TestScheduler", false, 4)
                    .getScheduler();
        }
        return scheduler;
    }

    /**
     * Deletes the job, retrying while its trigger is being removed. Quartz's deleteJob lists the job's triggers and
     * then unschedules each, failing with "Unable to unschedule trigger" if one is gone by then. Job listeners hear
     * of a run before the scheduler thread removes the one-shot trigger that fired it, so that can happen to a
     * test that deletes a job as soon as it has run. Each attempt lists the triggers afresh; a failure that persists
     * still fails the test.
     */
    public static void deleteJob(JobKey jobKey) throws Exception {
        for (int attempt = 1; ; attempt++) {
            try {
                scheduler().deleteJob(jobKey);
                return;
            } catch (SchedulerException e) {
                if (attempt == 10) {
                    throw e;
                }
            }
        }
    }
}
