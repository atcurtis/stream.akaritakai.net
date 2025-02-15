package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.InitDB;
import net.akaritakai.stream.debug.JobTouchTimerPlugin;
import net.akaritakai.stream.scheduling.jobs.*;
import org.quartz.*;
import org.quartz.impl.StdSchedulerFactory;
import org.quartz.plugins.history.LoggingJobHistoryPlugin;
import org.quartz.plugins.history.LoggingTriggerHistoryPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sqlite.JDBC;

import java.sql.*;
import java.util.Properties;

public final class SetupScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(SetupScheduler.class);

    Properties schedulerProperties = new Properties();

    public SetupScheduler() {
        schedulerProperties.setProperty("org.quartz.threadPool.class", org.quartz.simpl.SimpleThreadPool.class.getName());
        schedulerProperties.setProperty("org.quartz.threadPool.threadCount", "4");
        schedulerProperties.setProperty("org.quartz.jobStore.class", SqlLiteJobStoreTX.class.getName());
        schedulerProperties.setProperty("org.quartz.jobStore.driverDelegateClass", SqlLiteJDBCDelegate.class.getName());
        schedulerProperties.setProperty("org.quartz.jobStore.dataSource", "myDS");
        schedulerProperties.setProperty("org.quartz.jobStore.useProperties", "true");
        schedulerProperties.setProperty("org.quartz.dataSource.myDS.driver", JDBC.class.getName());
        schedulerProperties.setProperty("org.quartz.dataSource.myDS.URL", "jdbc:sqlite:scheduler.db");
        schedulerProperties.setProperty("org.quartz.scheduler.jmx.export", "true");
        schedulerProperties.setProperty("org.quartz.scheduler.jmx.objectName", "net.akaritakai.stream:type=Scheduler");
        schedulerProperties.setProperty("org.quartz.plugin.loggingJobHistory.class", LoggingJobHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.loggingTriggerHistory.class", LoggingTriggerHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.persistentTriggerHistory.class", PersistentTriggerHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.jobTouchTimer.class", JobTouchTimerPlugin.class.getName());
    }

    protected Connection getConnection() throws SQLException {
        return DriverManager.getConnection(schedulerProperties.getProperty("org.quartz.dataSource.myDS.URL"));
    }

    public void testConnection(Connection connection) throws Exception {
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM QRTZ_LOCKS")) {
            LOG.info("Database already initialized");
        } catch (SQLException ex) {
            LOG.warn("Attempting to reinitialize the database");
            InitDB.initialize(connection);
        }
    }

    public SchedulerFactory createFactory() throws Exception {
        StdSchedulerFactory schedulerFactory = new StdSchedulerFactory();

        try (Connection connection = getConnection()) {
            testConnection(connection);
        }

        schedulerFactory.initialize(schedulerProperties);

        return schedulerFactory;
    }

    public void setup(Scheduler scheduler) throws SchedulerException {
        if (!scheduler.checkExists(JobKey.jobKey("ChatEnable"))) {
            scheduler.addJob(JobBuilder.newJob(ChatEnableJob.class).withIdentity("ChatEnable").storeDurably().build(), false);
        }

        if (!scheduler.checkExists(JobKey.jobKey("ChatDisable"))) {
            scheduler.addJob(JobBuilder.newJob(ChatDisableJob.class).withIdentity("ChatDisable").storeDurably().build(), false);
        }

        if (!scheduler.checkExists(JobKey.jobKey("ChatSend"))) {
            scheduler.addJob(JobBuilder.newJob(ChatSendJob.class).withIdentity("ChatSend").storeDurably().build(), false);
        }

        if (!scheduler.checkExists(JobKey.jobKey("StreamPlay"))) {
            scheduler.addJob(JobBuilder.newJob(StreamPlayJob.class).withIdentity("StreamPlay").storeDurably().build(), false);
        }

        if (!scheduler.checkExists(JobKey.jobKey("StreamStop"))) {
            scheduler.addJob(JobBuilder.newJob(StreamStopJob.class).withIdentity("StreamStop").storeDurably().build(), false);
        }
    }

    public void initialize(Scheduler scheduler) throws SchedulerException {
        ListenerManager listenerManager = scheduler.getListenerManager();
        listenerManager.getJobListener("loggingJobHistory").getName();
        listenerManager.getTriggerListener("loggingTriggerHistory").getName();
        listenerManager.getTriggerListener("persistentTriggerHistory").getName();
        listenerManager.getJobListener("jobTouchTimer").getName();
        //listenerManager.addJobListener(new LoggingJobHistoryPlugin());
        //listenerManager.addTriggerListener(new LoggingTriggerHistoryPlugin());
    }
}
