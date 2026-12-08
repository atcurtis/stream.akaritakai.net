package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.HistoryEntry;
import net.akaritakai.stream.models.quartz.KeyEntry;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.*;
import org.quartz.utils.DBConnectionManager;

import java.sql.Connection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class TriggerHistoryTest {

    public static class NoopJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    public static class FailingJob implements Job {
        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            throw new JobExecutionException("boom");
        }
    }

    public static class SlowJob implements Job {
        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                throw new JobExecutionException(e);
            }
        }
    }

    private static List<HistoryEntry> fireOnce(Class<? extends Job> jobClass, String name) throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        JobKey jobKey = JobKey.jobKey(name + "-job", "test");
        TriggerKey triggerKey = TriggerKey.triggerKey(name, "test");
        scheduler.addJob(JobBuilder.newJob(jobClass).withIdentity(jobKey).storeDurably().build(), true);
        scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(triggerKey).forJob(jobKey)
                .startAt(new Date(System.currentTimeMillis() + 200)).build());
        scheduler.start();
        long deadline = System.currentTimeMillis() + 10_000;
        List<HistoryEntry> rows = List.of();
        while (System.currentTimeMillis() < deadline) {
            try (Connection conn = DBConnectionManager.getInstance().getConnection("myDS")) {
                rows = PersistentTriggerHistoryPlugin.readHistory(conn, 1000).stream()
                        .filter(e -> e.getTrigger().getName().equals(name))
                        .collect(Collectors.toList());
            }
            if (scheduler.getTrigger(triggerKey) == null && rows.size() >= 2) {
                break;
            }
            Thread.sleep(50);
        }
        assertNull("one-shot trigger should be deleted after firing", scheduler.getTrigger(triggerKey));
        return rows;
    }

    private static Optional<HistoryEntry> reason(List<HistoryEntry> rows, String reason) {
        return rows.stream().filter(e -> reason.equals(e.getReason())).findFirst();
    }

    @Test
    public void historySurvivesOneShotTriggerDeletion() throws Exception {
        List<HistoryEntry> rows = fireOnce(NoopJob.class, "hist-once");
        KeyEntry job = KeyEntry.builder().name("hist-once-job").group("test").build();
        HistoryEntry fired = reason(rows, "FIRED").orElseThrow(() -> new AssertionError("no FIRED row: " + rows));
        assertEquals(job, fired.getJob());
        assertNotNull(fired.getTime());
        HistoryEntry complete = reason(rows, "DELETE_TRIGGER")
                .orElseThrow(() -> new AssertionError("no completion row: " + rows));
        assertEquals(job, complete.getJob());
        assertNull(fired.getError());
    }

    @Test
    public void jobFailureIsRecorded() throws Exception {
        List<HistoryEntry> rows = fireOnce(FailingJob.class, "hist-fail");
        long deadline = System.currentTimeMillis() + 5_000;
        HistoryEntry fired = reason(rows, "FIRED").orElseThrow(() -> new AssertionError("no FIRED row: " + rows));
        while (fired.getError() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
            try (Connection conn = DBConnectionManager.getInstance().getConnection("myDS")) {
                fired = reason(PersistentTriggerHistoryPlugin.readHistory(conn, 1000).stream()
                        .filter(e -> e.getTrigger().getName().equals("hist-fail"))
                        .collect(Collectors.toList()), "FIRED").orElseThrow();
            }
        }
        assertEquals("boom", fired.getError());
    }
    @Test
    public void runDurationIsRecordedOnTheFiredRow() throws Exception {
        List<HistoryEntry> rows = fireOnce(SlowJob.class, "hist-slow");
        long deadline = System.currentTimeMillis() + 5_000;
        HistoryEntry fired = reason(rows, "FIRED").orElseThrow(() -> new AssertionError("no FIRED row: " + rows));
        while (fired.getDurationMs() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
            try (Connection conn = DBConnectionManager.getInstance().getConnection("myDS")) {
                fired = reason(PersistentTriggerHistoryPlugin.readHistory(conn, 1000).stream()
                        .filter(e -> e.getTrigger().getName().equals("hist-slow"))
                        .collect(Collectors.toList()), "FIRED").orElseThrow();
            }
        }
        assertNotNull("FIRED row should get a duration", fired.getDurationMs());
        assertTrue("duration " + fired.getDurationMs() + "ms should cover the 200ms run", fired.getDurationMs() >= 200);
        assertNull(fired.getError());
    }

    @Test
    public void migrateAddsTheDurationColumn() throws Exception {
        java.io.File file = java.io.File.createTempFile("history-migrate-duration-", ".db");
        file.deleteOnExit();
        try (Connection conn = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             java.sql.Statement stmt = conn.createStatement()) {
            // The table as the previous version created it.
            stmt.executeUpdate("CREATE TABLE HISTORY_TRIGGERS (EVENT_TIMESTAMP INTEGER NOT NULL,"
                    + "SCHED_NAME VARCHAR(120) NOT NULL,TRIGGER_NAME VARCHAR(200) NOT NULL,"
                    + "TRIGGER_GROUP VARCHAR(200) NOT NULL,INSTANCE_ID VARCHAR(200),REASON VARCHAR(30),"
                    + "RESULT VARCHAR(200),JOB_NAME VARCHAR(200),JOB_GROUP VARCHAR(200),ERROR VARCHAR(1000),"
                    + "PRIMARY KEY (EVENT_TIMESTAMP))");
            stmt.executeUpdate("INSERT INTO HISTORY_TRIGGERS VALUES (1000,'S','old','g','i1','FIRED',NULL,'j','g',NULL)");

            PersistentTriggerHistoryPlugin.migrate(conn);

            List<HistoryEntry> rows = PersistentTriggerHistoryPlugin.readHistory(conn, 10);
            assertEquals(1, rows.size());
            assertNull(rows.get(0).getDurationMs());
        }
    }

    @Test
    public void misfireReportedInsideQuartzTransactionIsRecorded() throws Exception {
        Scheduler scheduler = TestDatabase.scheduler();
        TriggerListener plugin = scheduler.getListenerManager().getTriggerListener("persistentTriggerHistory");
        assertNotNull("history plugin should be registered", plugin);
        Trigger trigger = TriggerBuilder.newTrigger().withIdentity("hist-misfire", "test")
                .forJob("hist-misfire-job", "test").build();
        // Quartz reports misfires while it holds the database write lock in its own transaction.
        try (Connection quartzTx = DBConnectionManager.getInstance().getConnection("myDS")) {
            quartzTx.setAutoCommit(false);
            try (java.sql.Statement stmt = quartzTx.createStatement()) {
                stmt.executeUpdate("UPDATE QRTZ_LOCKS SET LOCK_NAME=LOCK_NAME");
            }
            long start = System.currentTimeMillis();
            plugin.triggerMisfired(trigger);
            assertTrue("listener must not wait on Quartz's transaction", System.currentTimeMillis() - start < 1000);
            quartzTx.commit();
        }
        long deadline = System.currentTimeMillis() + 10_000;
        Optional<HistoryEntry> misfired = Optional.empty();
        while (misfired.isEmpty() && System.currentTimeMillis() < deadline) {
            try (Connection conn = DBConnectionManager.getInstance().getConnection("myDS")) {
                misfired = reason(PersistentTriggerHistoryPlugin.readHistory(conn, 1000).stream()
                        .filter(e -> e.getTrigger().getName().equals("hist-misfire"))
                        .collect(Collectors.toList()), "MISFIRED");
            }
            Thread.sleep(50);
        }
        assertTrue("no MISFIRED row", misfired.isPresent());
        assertEquals(KeyEntry.builder().name("hist-misfire-job").group("test").build(), misfired.get().getJob());
    }

    @Test
    public void migrateUpgradesOldTableKeepingRows() throws Exception {
        java.io.File file = java.io.File.createTempFile("history-migrate-", ".db");
        file.deleteOnExit();
        try (Connection conn = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             java.sql.Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE TABLE QRTZ_TRIGGERS (SCHED_NAME VARCHAR(120), TRIGGER_NAME VARCHAR(200),"
                    + " TRIGGER_GROUP VARCHAR(200), PRIMARY KEY (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP))");
            stmt.executeUpdate("CREATE TABLE HISTORY_TRIGGERS (EVENT_TIMESTAMP INTEGER NOT NULL,"
                    + "SCHED_NAME VARCHAR(120) NOT NULL,TRIGGER_NAME VARCHAR(200) NOT NULL,"
                    + "TRIGGER_GROUP VARCHAR(200) NOT NULL,INSTANCE_ID VARCHAR(200),REASON VARCHAR(30),"
                    + "RESULT VARCHAR(200),PRIMARY KEY (EVENT_TIMESTAMP),"
                    + "FOREIGN KEY (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)"
                    + " REFERENCES QRTZ_TRIGGERS(SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP))");
            stmt.executeUpdate("INSERT INTO HISTORY_TRIGGERS VALUES (1000,'S','old','g','i1','FIRED',NULL)");

            PersistentTriggerHistoryPlugin.migrate(conn);
            PersistentTriggerHistoryPlugin.migrate(conn); // idempotent

            try (java.sql.ResultSet rs = stmt.executeQuery("PRAGMA foreign_key_list(HISTORY_TRIGGERS)")) {
                assertFalse("foreign key should be dropped", rs.next());
            }
            List<HistoryEntry> rows = PersistentTriggerHistoryPlugin.readHistory(conn, 10);
            assertEquals(1, rows.size());
            assertEquals("old", rows.get(0).getTrigger().getName());
            assertNull(rows.get(0).getJob());
            assertNull(rows.get(0).getError());
        }
    }

    @Test
    public void migrateFailingMidRebuildKeepsOldTable() throws Exception {
        java.io.File file = java.io.File.createTempFile("history-migrate-fail-", ".db");
        file.deleteOnExit();
        try (Connection conn = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             java.sql.Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE TABLE QRTZ_TRIGGERS (SCHED_NAME VARCHAR(120), TRIGGER_NAME VARCHAR(200),"
                    + " TRIGGER_GROUP VARCHAR(200), PRIMARY KEY (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP))");
            stmt.executeUpdate("CREATE TABLE HISTORY_TRIGGERS (EVENT_TIMESTAMP INTEGER NOT NULL,"
                    + "SCHED_NAME VARCHAR(120) NOT NULL,TRIGGER_NAME VARCHAR(200) NOT NULL,"
                    + "TRIGGER_GROUP VARCHAR(200) NOT NULL,INSTANCE_ID VARCHAR(200),REASON VARCHAR(30),"
                    + "RESULT VARCHAR(200),PRIMARY KEY (EVENT_TIMESTAMP),"
                    + "FOREIGN KEY (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)"
                    + " REFERENCES QRTZ_TRIGGERS(SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP))");
            stmt.executeUpdate("INSERT INTO HISTORY_TRIGGERS VALUES (1000,'S','old','g','i1','FIRED',NULL)");

            // Fail the last step of the rebuild, as a crash between DROP and RENAME would.
            Connection failing = failOn(conn, "RENAME");
            assertThrows(java.sql.SQLException.class, () -> PersistentTriggerHistoryPlugin.migrate(failing));

            try (java.sql.ResultSet rs = stmt.executeQuery("SELECT TRIGGER_NAME FROM HISTORY_TRIGGERS")) {
                assertTrue("old table should survive", rs.next());
                assertEquals("old", rs.getString(1));
            }

            PersistentTriggerHistoryPlugin.migrate(conn);
            assertEquals(1, PersistentTriggerHistoryPlugin.readHistory(conn, 10).size());
        }
    }

    /** Wraps a connection so statements whose SQL contains {@code marker} throw. */
    private static Connection failOn(Connection conn, String marker) {
        return (Connection) java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                    Object result = method.invoke(conn, args);
                    if (result instanceof java.sql.Statement && !(result instanceof java.sql.PreparedStatement)) {
                        java.sql.Statement real = (java.sql.Statement) result;
                        return java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),
                                new Class<?>[] {java.sql.Statement.class}, (p, m, a) -> {
                                    if (m.getName().startsWith("execute") && a != null
                                            && String.valueOf(a[0]).contains(marker)) {
                                        throw new java.sql.SQLException("simulated failure");
                                    }
                                    try {
                                        return m.invoke(real, a);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
                    }
                    return result;
                });
    }
}
