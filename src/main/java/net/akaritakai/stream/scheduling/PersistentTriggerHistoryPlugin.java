package net.akaritakai.stream.scheduling;

import org.quartz.JobExecutionContext;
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
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;

public class PersistentTriggerHistoryPlugin extends TriggerListenerSupport implements SchedulerPlugin {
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
            try (Statement stmt = conn.createStatement()) {
                try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM HISTORY_TRIGGERS")) {
                    getLog().info("Database already initialized");
                } catch (SQLException ex) {
                    getLog().warn("Attempting to reinitialize the database");
                    stmt.executeUpdate("CREATE TABLE HISTORY_TRIGGERS ("
                            + "EVENT_TIMESTAMP INTEGER NOT NULL,"
                            + "SCHED_NAME VARCHAR(120) NOT NULL,"
                            + "TRIGGER_NAME VARCHAR(200) NOT NULL,"
                            + "TRIGGER_GROUP VARCHAR(200) NOT NULL,"
                            + "INSTANCE_ID VARCHAR(200),"
                            + "REASON VARCHAR(30),"
                            + "RESULT VARCHAR(200),"
                            + "PRIMARY KEY (EVENT_TIMESTAMP),"
                            + "FOREIGN KEY (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)"
                            + "REFERENCES QRTZ_JOB_DETAILS(SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)"
                            + ")");
                    stmt.executeUpdate("CREATE INDEX IDX_HISTORY_TRIGGER "
                            + "ON HISTORY_TRIGGERS (SCHED_NAME,TRIGGER_NAME,TRIGGER_GROUP)");
                }
            }
        } catch (SQLException ex) {
            throw new SchedulerException(ex);
        }

        scheduler.getListenerManager().addTriggerListener(this,  EverythingMatcher.allTriggers());
    }

    protected Connection getConnection() throws SQLException {
        return dataSource.getConnection("myDS");
    }

    @Override
    public void start() {
    }

    @Override
    public void shutdown() {
    }

    private long lastInsertTime;

    protected synchronized void insertEvent(Trigger trigger, String instanceId, String reason, String result) {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(true);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO HISTORY_TRIGGERS "
                    + "VALUES (?,?,?,?,?,?,?)")) {
                Instant now = Instant.now();
                while (now.toEpochMilli() <= lastInsertTime) {
                    LockSupport.parkUntil(now.toEpochMilli() + 1);
                    now = Instant.now();
                }
                lastInsertTime = now.toEpochMilli();
                stmt.setLong(1, now.toEpochMilli());
                stmt.setString(2, schedulerName);
                stmt.setString(3, trigger.getKey().getName());
                stmt.setString(4, trigger.getKey().getGroup());

                stmt.setString(5, instanceId);
                stmt.setString(6, reason);
                stmt.setString(7, result);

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
}
