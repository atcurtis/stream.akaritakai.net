package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.JobExecution;
import net.akaritakai.stream.models.quartz.KeyEntry;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ExecutingJobsTest {
    static final CountDownLatch STARTED = new CountDownLatch(1);
    static final CountDownLatch RELEASE = new CountDownLatch(1);

    public static class BlockingJob implements Job {
        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            STARTED.countDown();
            try {
                RELEASE.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new JobExecutionException(e);
            }
        }
    }

    @Test
    public void aRunningJobNamesTheTriggerThatFiredIt() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        JobKey jobKey = JobKey.jobKey("blocking", "executing-test");
        TriggerKey triggerKey = TriggerKey.triggerKey("blocking-once", "executing-test");
        scheduler.scheduleJob(JobBuilder.newJob(BlockingJob.class).withIdentity(jobKey).build(),
                TriggerBuilder.newTrigger().withIdentity(triggerKey).startNow().build());
        scheduler.start();
        try {
            assertTrue("job should start", STARTED.await(10, TimeUnit.SECONDS));
            JobExecutionContext running = scheduler.getCurrentlyExecutingJobs().stream()
                    .filter(c -> c.getJobDetail().getKey().equals(jobKey)).findFirst().orElseThrow();

            JobExecution execution = ScheduleManager.jobExecution(running);

            assertNotNull("the trigger should be included", execution.getTrigger());
            assertEquals(KeyEntry.builder().name("blocking-once").group("executing-test").build(),
                    execution.getTrigger().getKey());
        } finally {
            RELEASE.countDown();
        }
    }
}
