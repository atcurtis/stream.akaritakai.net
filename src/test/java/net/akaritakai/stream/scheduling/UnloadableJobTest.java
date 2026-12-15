package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Date;
import java.util.UUID;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.JobEntry;
import net.akaritakai.stream.scheduling.jobs.DoesNothing;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobBuilder;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.utils.DBConnectionManager;

/** A stored job whose class this build doesn't have, as after going back to an older version. */
@Category(UnitTests.class)
public class UnloadableJobTest {
    private static final String MISSING = "net.akaritakai.stream.scheduling.jobs.FromANewerVersionJob";

    private Scheduler scheduler;
    private JobKey job;
    private TriggerKey trigger;

    @Before
    public void setUp() throws Exception {
        scheduler = TestDatabase.scheduler();
        String id = UUID.randomUUID().toString();
        job = JobKey.jobKey("job-" + id, "unloadable-test");
        trigger = TriggerKey.triggerKey("trigger-" + id, "unloadable-test");
        scheduler.addJob(JobBuilder.newJob(DoesNothing.class).withIdentity(job).withDescription("still here")
                .storeDurably().build(), false);
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(trigger).forJob(job)
                .startAt(new Date(System.currentTimeMillis() + 3_600_000)).build());
    }

    @After
    public void tearDown() throws Exception {
        scheduler.deleteJob(job);
    }

    private void loseTheClass() throws Exception {
        try (Connection connection = DBConnectionManager.getInstance().getConnection("myDS")) {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE QRTZ_JOB_DETAILS SET JOB_CLASS_NAME = ? WHERE JOB_NAME = ?")) {
                update.setString(1, MISSING);
                update.setString(2, job.getName());
                assertEquals(1, update.executeUpdate());
            }
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        }
    }

    @Test
    public void aLoadableJobHasNoError() throws Exception {
        JobEntry entry = ScheduleManager.jobEntry(scheduler, job);

        assertEquals(DoesNothing.class.getName(), entry.getClazz());
        assertEquals("still here", entry.getDescription());
        assertNull(entry.getError());
    }

    @Test
    public void aJobWhoseClassIsMissingIsStillDescribed() throws Exception {
        loseTheClass();

        JobEntry entry = ScheduleManager.jobEntry(scheduler, job);

        assertEquals(job.getName(), entry.getKey().getName());
        assertEquals(job.getGroup(), entry.getKey().getGroup());
        assertTrue(entry.getError(), entry.getError().contains(MISSING));
        assertFalse(entry.isInterruptible());
    }

    @Test
    public void aJobWhoseClassIsMissingCanBeDeletedWithItsTriggers() throws Exception {
        loseTheClass();

        assertTrue(scheduler.deleteJob(job));

        assertFalse(scheduler.checkExists(job));
        assertFalse(scheduler.checkExists(trigger));
    }

    @Test
    public void aJobDeletedMeanwhileHasNoEntry() throws Exception {
        assertNull(ScheduleManager.jobEntry(scheduler, JobKey.jobKey("never-existed", "unloadable-test")));
    }
}
