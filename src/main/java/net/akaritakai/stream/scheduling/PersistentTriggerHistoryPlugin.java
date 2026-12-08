package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.models.quartz.HistoryEntry;
import net.akaritakai.stream.models.quartz.KeyEntry;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobListener;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.impl.matchers.EverythingMatcher;
import org.quartz.listeners.TriggerListenerSupport;
import org.quartz.spi.ClassLoadHelper;
import org.quartz.spi.SchedulerPlugin;
import org.quartz.utils.DBConnectionManager;

import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Records every trigger firing, misfire and completion in HISTORY_TRIGGERS, with the job it ran and,
 * if the job threw, the error. One-shot triggers are deleted by Quartz once they fire, so this table is
 * the only record that a scheduled change ran.
 *
 * <p>Writes go through one background thread, in event order. Quartz reports misfires from inside its own
 * write transaction, so writing on the calling thread would wait on that transaction and fail with
 * SQLITE_BUSY.
 */
public class PersistentTriggerHistoryPlugin extends TriggerListenerSupport implements SchedulerPlugin, JobListener {
    private static final String CREATE_TABLE = "CREATE TABLE %s ("
            + "EVENT_TIMESTAMP INTEGER NOT NULL,"
            + "SCHED_NAME VARCHAR(120) NOT NULL,"
            + "TRIGGER_NAME VARCHAR(200) NOT NULL,"
            + "TRIGGER_GROUP VARCHAR(200) NOT NULL,"
            + "INSTANCE_ID VARCHAR(200),"
            + "REASON VARCHAR(30),"
            + "RESULT VARCHAR(200),"
            + "JOB_NAME VARCHAR(200),"
            + "JOB_GROUP VARCHAR(200),"
            + "ERROR VARCHAR(1000),"
            + "DURATION_MS INTEGER,"
            + "PRIMARY KEY (EVENT_TIMESTAMP))";

    private String name;
    private DBConnectionManager dataSource;
    private String schedulerName;

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void initialize(String name, Scheduler scheduler, ClassLoadHelper loadHelper) throws SchedulerException {
        getLog().info("initialize {}", name);
        this.name = name;
        schedulerName = scheduler.getSchedulerName();
        dataSource = DBConnectionManager.getInstance();

        try (Connection conn = getConnection()) {
            migrate(conn);
        } catch (SQLException ex) {
            throw new SchedulerException(ex);
        }

        scheduler.getListenerManager().addTriggerListener(this, EverythingMatcher.allTriggers());
        scheduler.getListenerManager().addJobListener(this, EverythingMatcher.allJobs());
    }

    /**
     * Creates the table, or brings an older one up to date: adds the job, error and duration columns, and drops the
     * foreign key to QRTZ_TRIGGERS, which referenced triggers that Quartz deletes after they fire.
     */
    static void migrate(Connection conn) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        // One transaction (SQLite DDL is transactional): a failure mid-rebuild leaves the old table intact.
        conn.setAutoCommit(false);
        boolean committed = false;
        try (Statement stmt = conn.createStatement()) {
            if (!tableExists(conn, "HISTORY_TRIGGERS")) {
                stmt.executeUpdate(String.format(CREATE_TABLE, "HISTORY_TRIGGERS"));
            } else if (hasForeignKey(conn)) {
                stmt.executeUpdate("DROP TABLE IF EXISTS HISTORY_TRIGGERS_NEW");
                stmt.executeUpdate(String.format(CREATE_TABLE, "HISTORY_TRIGGERS_NEW"));
                stmt.executeUpdate("INSERT INTO HISTORY_TRIGGERS_NEW"
                        + " (EVENT_TIMESTAMP,SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP,INSTANCE_ID,REASON,RESULT)"
                        + " SELECT EVENT_TIMESTAMP,SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP,INSTANCE_ID,REASON,RESULT"
                        + " FROM HISTORY_TRIGGERS");
                stmt.executeUpdate("DROP TABLE HISTORY_TRIGGERS");
                stmt.executeUpdate("ALTER TABLE HISTORY_TRIGGERS_NEW RENAME TO HISTORY_TRIGGERS");
            } else {
                Set<String> columns = columns(conn);
                for (String column : new String[]{"JOB_NAME VARCHAR(200)", "JOB_GROUP VARCHAR(200)", "ERROR VARCHAR(1000)",
                        "DURATION_MS INTEGER"}) {
                    if (!columns.contains(column.substring(0, column.indexOf(' ')))) {
                        stmt.executeUpdate("ALTER TABLE HISTORY_TRIGGERS ADD COLUMN " + column);
                    }
                }
            }
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS IDX_HISTORY_TRIGGER "
                    + "ON HISTORY_TRIGGERS (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS IDX_HISTORY_INSTANCE ON HISTORY_TRIGGERS (INSTANCE_ID)");
            conn.commit();
            committed = true;
        } finally {
            if (!committed) {
                conn.rollback();
            }
            conn.setAutoCommit(autoCommit);
        }
    }

    private static boolean tableExists(Connection conn, String table) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?")) {
            stmt.setString(1, table);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean hasForeignKey(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("PRAGMA foreign_key_list(HISTORY_TRIGGERS)")) {
            return rs.next();
        }
    }

    private static Set<String> columns(Connection conn) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("PRAGMA table_info(HISTORY_TRIGGERS)")) {
            while (rs.next()) {
                columns.add(rs.getString("name").toUpperCase());
            }
        }
        return columns;
    }

    /** Newest first. */
    public static List<HistoryEntry> readHistory(Connection conn, int limit) throws SQLException {
        List<HistoryEntry> entries = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT EVENT_TIMESTAMP,TRIGGER_NAME,TRIGGER_GROUP,"
                + "JOB_NAME,JOB_GROUP,REASON,RESULT,ERROR,DURATION_MS FROM HISTORY_TRIGGERS"
                + " ORDER BY EVENT_TIMESTAMP DESC LIMIT ?")) {
            stmt.setInt(1, limit);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String jobName = rs.getString(4);
                    entries.add(HistoryEntry.builder()
                            .time(Instant.ofEpochMilli(rs.getLong(1)))
                            .trigger(KeyEntry.builder().name(rs.getString(2)).group(rs.getString(3)).build())
                            .job(jobName == null ? null : KeyEntry.builder().name(jobName).group(rs.getString(5)).build())
                            .reason(rs.getString(6))
                            .result(rs.getString(7))
                            .error(rs.getString(8))
                            .durationMs(rs.getObject(9) == null ? null : rs.getLong(9))
                            .build());
                }
            }
        }
        return entries;
    }

    protected Connection getConnection() throws SQLException {
        return dataSource.getConnection("myDS");
    }

    @Override
    public void start() {
    }

    @Override
    public void shutdown() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                getLog().warn("Trigger history writer did not finish; some events may be lost");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "trigger-history-writer");
        thread.setDaemon(true);
        return thread;
    });

    private long lastInsertTime;

    /** Takes a unique, increasing timestamp now and queues the insert behind earlier writes. */
    protected synchronized void insertEvent(Trigger trigger, String instanceId, String reason, String result) {
        long now = Instant.now().toEpochMilli();
        while (now <= lastInsertTime) {
            LockSupport.parkUntil(now + 1);
            now = Instant.now().toEpochMilli();
        }
        lastInsertTime = now;
        long timestamp = now;
        submit(() -> writeEvent(timestamp, trigger, instanceId, reason, result));
    }

    private void submit(Runnable write) {
        try {
            writer.execute(write);
        } catch (RejectedExecutionException ex) {
            getLog().warn("Trigger history writer is shut down; event not recorded");
        }
    }

    private void writeEvent(long timestamp, Trigger trigger, String instanceId, String reason, String result) {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(true);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO HISTORY_TRIGGERS"
                    + " (EVENT_TIMESTAMP,SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP,INSTANCE_ID,REASON,RESULT,JOB_NAME,JOB_GROUP)"
                    + " VALUES (?,?,?,?,?,?,?,?,?)")) {
                stmt.setLong(1, timestamp);
                stmt.setString(2, schedulerName);
                stmt.setString(3, trigger.getKey().getName());
                stmt.setString(4, trigger.getKey().getGroup());

                stmt.setString(5, instanceId);
                stmt.setString(6, reason);
                stmt.setString(7, result);
                stmt.setString(8, trigger.getJobKey() == null ? null : trigger.getJobKey().getName());
                stmt.setString(9, trigger.getJobKey() == null ? null : trigger.getJobKey().getGroup());

                stmt.executeUpdate();
            }
        } catch (Exception ex) {
            getLog().error("Unable to insert event", ex);
        }
    }

    @Override
    public void triggerFired(Trigger trigger, JobExecutionContext context) {
        insertEvent(trigger, context.getFireInstanceId(), "FIRED", null);
    }

    @Override
    public void triggerMisfired(Trigger trigger) {
        insertEvent(trigger, null, "MISFIRED", null);
    }

    @Override
    public void triggerComplete(Trigger trigger, JobExecutionContext context, Trigger.CompletedExecutionInstruction triggerInstructionCode) {
        insertEvent(trigger, null, String.valueOf(triggerInstructionCode),
                Optional.ofNullable(context.getResult()).map(String::valueOf).orElse(null));
    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
    }

    @Override
    public void jobExecutionVetoed(JobExecutionContext context) {
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
        String message = jobException == null ? null : errorMessage(jobException);
        long runTime = context.getJobRunTime();
        Long durationMs = runTime < 0 ? null : runTime;
        String instanceId = context.getFireInstanceId();
        // Queued on the writer so it runs after the FIRED insert it updates.
        submit(() -> {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(true);
                try (PreparedStatement stmt = conn.prepareStatement("UPDATE HISTORY_TRIGGERS SET ERROR=?,DURATION_MS=?"
                        + " WHERE INSTANCE_ID=? AND REASON='FIRED'")) {
                    stmt.setString(1, message);
                    stmt.setObject(2, durationMs);
                    stmt.setString(3, instanceId);
                    stmt.executeUpdate();
                }
            } catch (Exception ex) {
                getLog().error("Unable to record job outcome", ex);
            }
        });
    }

    static String errorMessage(Throwable t) {
        Throwable current = t;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isEmpty()) {
                String message = current.getMessage();
                return message.length() > 1000 ? message.substring(0, 1000) : message;
            }
            current = current.getCause();
        }
        return t.getClass().getName();
    }
}
