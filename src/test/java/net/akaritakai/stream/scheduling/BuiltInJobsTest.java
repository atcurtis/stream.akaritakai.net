package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.jobs.ChatEnableJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;

import java.util.Date;
import java.util.Map;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class BuiltInJobsTest {
    /** Each built-in job, with the job data keys its description must document. */
    private static final Map<String, String[]> PARAMETERS = Map.of(
            "ChatEnable", new String[]{},
            "ChatDisable", new String[]{},
            "ChatSend", new String[]{"ChatMessageType", "nickname", "message"},
            "StreamPlay", new String[]{"streamName", "seekTime", "delay", "startAt"},
            "StreamStop", new String[]{},
            "StreamPrefetch", new String[]{"streamName", "seekTime"},
            "SetVariables", new String[]{"__delete__"},
            "Script", new String[]{"scriptName", "scriptGroup"},
            "DoesNothing", new String[]{});

    @Test
    public void everyBuiltInJobDescribesItselfAndItsParameters() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        ScheduleManager.installJobs(scheduler);
        PARAMETERS.forEach((name, keys) -> {
            String description;
            try {
                description = scheduler.getJobDetail(JobKey.jobKey(name)).getDescription();
            } catch (SchedulerException e) {
                throw new AssertionError(e);
            }
            assertNotNull(name + " has no description", description);
            for (String key : keys) {
                assertTrue(name + " description should document " + key + ": " + description, description.contains(key));
            }
            if (keys.length == 0) {
                assertTrue(name + " should say it takes no parameters: " + description,
                        description.contains("No job parameters"));
            }
        });
    }

    @Test
    public void existingJobGetsTheDescriptionAndKeepsItsTriggersAndData() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        // Its own job, not a built-in one: the other test checks those in parallel.
        JobKey key = JobKey.jobKey("ChatEnable-upgrade");
        // As an older server stored it: no description.
        scheduler.addJob(JobBuilder.newJob(ChatEnableJob.class).withIdentity(key).usingJobData("kept", "yes")
                .storeDurably().build(), true);
        TriggerKey triggerKey = TriggerKey.triggerKey("builtin-desc", "test");
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(triggerKey).forJob(key)
                .startAt(new Date(System.currentTimeMillis() + 3_600_000)).build());
        try {
            ScheduleManager.installJob(scheduler, key.getName(), ChatEnableJob.class, ChatEnableJob.DESCRIPTION);

            JobDetail job = scheduler.getJobDetail(key);
            assertEquals(ChatEnableJob.DESCRIPTION, job.getDescription());
            assertEquals("yes", job.getJobDataMap().getString("kept"));
            assertNotNull("trigger should survive", scheduler.getTrigger(triggerKey));
        } finally {
            scheduler.deleteJob(key);
        }
    }
}
