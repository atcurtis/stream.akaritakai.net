package net.akaritakai.stream.scheduling;

import io.vertx.core.Vertx;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.InitDB;
import net.akaritakai.stream.chat.ChatManagerMBean;
import net.akaritakai.stream.discord.DiscordManagerMBean;
import net.akaritakai.stream.config.Config;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.config.ShutdownAction;
import net.akaritakai.stream.debug.JobTouchTimerPlugin;
import net.akaritakai.stream.debug.TouchTimer;
import net.akaritakai.stream.handler.RouterHelper;
import net.akaritakai.stream.handler.quartz.*;
import net.akaritakai.stream.handler.script.*;
import net.akaritakai.stream.handler.state.*;
import net.akaritakai.stream.models.quartz.HistoryEntry;
import net.akaritakai.stream.models.quartz.JobEntry;
import net.akaritakai.stream.models.quartz.JobExecution;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.TriggerEntry;
import net.akaritakai.stream.models.quartz.response.StatusResponse;
import net.akaritakai.stream.scheduling.jobs.*;
import net.akaritakai.stream.script.ScriptManagerMBean;
import net.akaritakai.stream.streamer.StreamerMBean;
import org.quartz.*;
import org.quartz.impl.StdSchedulerFactory;
import org.quartz.impl.matchers.GroupMatcher;
import org.quartz.plugins.history.LoggingJobHistoryPlugin;
import org.quartz.plugins.history.LoggingTriggerHistoryPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sqlite.JDBC;

import javax.management.NotificationBroadcasterSupport;
import java.sql.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.Date;
import java.util.stream.Collectors;

import static net.akaritakai.stream.config.GlobalNames.*;
import static net.akaritakai.stream.scheduling.Utils.*;

public class ScheduleManager extends NotificationBroadcasterSupport implements ScheduleManagerMBean {

    private static final Logger LOG = LoggerFactory.getLogger(ScheduleManager.class);

    private final Scheduler _scheduler;

    private static final int MIN_THREADS = 4;
    /** How long shutting down waits for running jobs, such as the Server-Shutdown event's, to finish. */
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);

    public ScheduleManager(TouchTimer timer, ConfigData config) throws Exception {
        LOG.debug("construction");
        _scheduler = createFactory(JDBC_URL, "QuartzScheduler", true, threadCount(config)).getScheduler();
        _scheduler.getListenerManager().addJobListener(new SchedulerRetryListener());
        timer.touch("scheduler created");
    }

    /** How many jobs may run at once: the config's schedulerThreads, but at least {@value #MIN_THREADS}. */
    static int threadCount(ConfigData config) {
        Integer threads = config.getSchedulerThreads();
        if (threads == null) {
            return MIN_THREADS;
        }
        if (threads < MIN_THREADS) {
            LOG.warn("schedulerThreads is {}; using the minimum, {}", threads, MIN_THREADS);
            return MIN_THREADS;
        }
        return threads;
    }

    public static SchedulerFactory createFactory(String jdbcUrl, String schedulerName, boolean jmxExport,
                                                 int threads) throws Exception {
        StdSchedulerFactory schedulerFactory = new StdSchedulerFactory();
        Properties schedulerProperties = new Properties();
        schedulerProperties.setProperty("org.quartz.scheduler.instanceName", schedulerName);
        schedulerProperties.setProperty("org.quartz.threadPool.class", org.quartz.simpl.SimpleThreadPool.class.getName());
        schedulerProperties.setProperty("org.quartz.threadPool.threadCount", String.valueOf(threads));
        schedulerProperties.setProperty("org.quartz.jobStore.class", SqlLiteJobStoreTX.class.getName());
        schedulerProperties.setProperty("org.quartz.jobStore.driverDelegateClass", SqlLiteJDBCDelegate.class.getName());
        schedulerProperties.setProperty("org.quartz.jobStore.dataSource", "myDS");
        schedulerProperties.setProperty("org.quartz.jobStore.useProperties", "true");
        schedulerProperties.setProperty("org.quartz.dataSource.myDS.driver", JDBC.class.getName());
        schedulerProperties.setProperty("org.quartz.dataSource.myDS.URL", jdbcUrl);
        schedulerProperties.setProperty("org.quartz.scheduler.jmx.export", String.valueOf(jmxExport));
        schedulerProperties.setProperty("org.quartz.scheduler.jmx.objectName", "net.akaritakai.stream:type=Scheduler");
        schedulerProperties.setProperty("org.quartz.plugin.loggingJobHistory.class", LoggingJobHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.loggingTriggerHistory.class", LoggingTriggerHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.persistentTriggerHistory.class", PersistentTriggerHistoryPlugin.class.getName());
        schedulerProperties.setProperty("org.quartz.plugin.jobTouchTimer.class", JobTouchTimerPlugin.class.getName());

        try (Connection connection = DriverManager.getConnection(schedulerProperties.getProperty("org.quartz.dataSource.myDS.URL"));
             Statement statement = connection.createStatement()) {
            InitDB.initDB(statement);
        }

        schedulerFactory.initialize(schedulerProperties);

        return schedulerFactory;
    }

    public void setup() throws SchedulerException {
        installJobs(scheduler());
    }

    /**
     * Adds the built-in jobs, and brings the description of any that already exist up to date,
     * keeping their job data and triggers.
     */
    static synchronized void installJobs(Scheduler scheduler) throws SchedulerException {
        LOG.debug("installing default jobs");
        installJob(scheduler, "ChatEnable", ChatEnableJob.class, ChatEnableJob.DESCRIPTION);
        installJob(scheduler, "ChatDisable", ChatDisableJob.class, ChatDisableJob.DESCRIPTION);
        installJob(scheduler, "ChatSend", ChatSendJob.class, ChatSendJob.DESCRIPTION);
        installJob(scheduler, "ChatCommand", ChatCommandJob.class, ChatCommandJob.DESCRIPTION);
        installJob(scheduler, "StreamPlay", StreamPlayJob.class, StreamPlayJob.DESCRIPTION);
        installJob(scheduler, "SetVariables", SetVariablesJob.class, SetVariablesJob.DESCRIPTION);
        installJob(scheduler, "StreamStop", StreamStopJob.class, StreamStopJob.DESCRIPTION);
        installJob(scheduler, "StreamPrefetch", StreamPrefetchJob.class, StreamPrefetchJob.DESCRIPTION);
        installJob(scheduler, "Script", ScriptJob.class, ScriptJob.DESCRIPTION);
        installJob(scheduler, "DoesNothing", DoesNothing.class, DoesNothing.DESCRIPTION);
    }

    static void installJob(Scheduler scheduler, String name, Class<? extends Job> jobClass, String description)
            throws SchedulerException {
        JobDetail existing = scheduler.getJobDetail(JobKey.jobKey(name));
        if (existing == null) {
            try {
                scheduler.addJob(JobBuilder.newJob(jobClass).withIdentity(name).withDescription(description)
                        .storeDurably().build(), false);
                return;
            } catch (ObjectAlreadyExistsException e) {
                existing = scheduler.getJobDetail(JobKey.jobKey(name)); // added meanwhile; update it instead
            }
        }
        if (!description.equals(existing.getDescription())) {
            // Replacing a job keeps its triggers.
            scheduler.addJob(existing.getJobBuilder().withDescription(description).build(), true);
        }
    }

    public static void register(Vertx vertx, RouterHelper router, CheckAuth auth) {
        LOG.debug("registering vertx handlers");
        router.registerPostApiHandler("/quartz/execute", new ExecuteHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/status", new StatusHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/standby", new StandbyHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/pauseAll", new PauseAllHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/resumeAll", new ResumeAllHandler(vertx, auth));

        router.registerPostApiHandler("/quartz/history", new HistoryHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/events", new SchedulerEventsHandler(vertx, auth, SchedulerEvents.GLOBAL));
        router.registerPostApiHandler("/quartz/jobs", new JobsHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/current", new ExecutingJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/create", new CreateJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/delete", new DeleteJobsHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/interrupt", new InterruptJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/pause", new PauseJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/resume", new ResumeJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/job/trigger", new TriggerJobHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/triggers", new TriggersHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/create", new CreateTriggerHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/update", new UpdateTriggerHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/reset", new ResetTriggerHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/pause", new PauseTriggerHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/resume", new ResumeTriggerHandler(vertx, auth));
        router.registerPostApiHandler("/quartz/trigger/delete", new DeleteTriggerHandler(vertx, auth));

        router.registerPostApiHandler("/state/list", new StateListHandler(vertx, auth));
        router.registerPostApiHandler("/state/set", new StateSetHandler(vertx, auth));
        router.registerPostApiHandler("/state/delete", new StateDeleteHandler(vertx, auth));

        router.registerPostApiHandler("/script/list", new ScriptListHandler(vertx, auth));
        router.registerPostApiHandler("/script/load", new ScriptLoadHandler(vertx, auth));
        router.registerPostApiHandler("/script/save", new ScriptSaveHandler(vertx, auth));
        router.registerPostApiHandler("/script/delete", new ScriptDeleteHandler(vertx, auth));
    }

    public Scheduler scheduler() {
        return _scheduler;
    }

    @Override
    public void triggerIfExists(String message, String chat, Map<String, String> jobDataMap) {
        Utils.triggerIfExists(_scheduler, message, chat, new JobDataMap(jobDataMap));
    }

    @Override
    public void triggerIfExists(String message, String chat) {
        Utils.triggerIfExists(_scheduler, message, chat);
    }

    @Override
    public void triggerIfExists(String message) {
        Utils.triggerIfExists(_scheduler, message);
    }

    @Override
    public void fireAutoEvent(String event, Map<String, String> details) {
        EventTriggers.fireAutoTrigger(_scheduler, event, details);
    }

    @Override
    public StatusResponse getMetaData() throws SchedulerException {
        SchedulerMetaData metadata =  _scheduler.getMetaData();
        return StatusResponse.builder()
                .schedName(metadata.getSchedulerName())
                .schedInst(metadata.getSchedulerInstanceId())
                .schedClass(metadata.getSchedulerClass().getName())
                .isRemote(metadata.isSchedulerRemote())
                .started(metadata.isStarted())
                .isInStandbyMode(metadata.isInStandbyMode())
                .shutdown(metadata.isShutdown())
                .startTime(Optional.ofNullable(metadata.getRunningSince()).map(Date::toString).orElse(null))
                .numJobsExec(metadata.getNumberOfJobsExecuted())
                .jsClass(metadata.getJobStoreClass().getName())
                .jsPersistent(metadata.isJobStoreSupportsPersistence())
                .jsClustered(metadata.isJobStoreClustered())
                .tpClass(metadata.getThreadPoolClass().getName())
                .tpSize(metadata.getThreadPoolSize())
                .build();
    }

    @Override
    public boolean isInStandbyMode() throws SchedulerException {
        return _scheduler.isInStandbyMode();
    }

    @Override
    public void standby() throws SchedulerException {
        _scheduler.standby();
    }

    @Override
    public void pauseAll() throws SchedulerException {
        _scheduler.pauseAll();
    }

    @Override
    public void resumeAll() throws SchedulerException {
        _scheduler.resumeAll();
    }

    @Override
    public Set<KeyEntry> getJobKeys(String groupPrefix) throws SchedulerException {
        return  _scheduler.getJobKeys(groupPrefix == null
                ? GroupMatcher.anyJobGroup()
                : GroupMatcher.jobGroupStartsWith(groupPrefix))
                .stream().map(Utils::keyEntry)
                .collect(Collectors.toSet());
    }

    @Override
    public JobEntry getJobDetail(KeyEntry jobKey) throws SchedulerException {
        return jobEntry(_scheduler, jobKey(jobKey));
    }

    /**
     * The job, or null if there is none (any more). A job whose class this version doesn't have, as after going
     * back to an older version, is described by its key and an error.
     */
    static JobEntry jobEntry(Scheduler scheduler, JobKey key) throws SchedulerException {
        JobDetail detail;
        try {
            detail = scheduler.getJobDetail(key);
        } catch (JobPersistenceException e) {
            if (!(e.getCause() instanceof ClassNotFoundException)) {
                throw e;
            }
            return JobEntry.builder()
                    .key(keyEntry(key))
                    .error("This version has no class " + e.getCause().getMessage())
                    .build();
        }
        return detail == null ? null : jobEntry(detail);
    }

    private static JobEntry jobEntry(JobDetail detail) {
        return JobEntry.builder()
                .key(keyEntry(detail.getKey()))
                .clazz(detail.getJobClass().getName())
                .jobDataMap(jobDataMap(detail.getJobDataMap()))
                .description(detail.getDescription())
                .durable(detail.isDurable())
                .persist(detail.isPersistJobDataAfterExecution())
                .concurrent(!detail.isConcurrentExecutionDisallowed())
                .recoverable(detail.requestsRecovery())
                .interruptible(InterruptableJob.class.isAssignableFrom(detail.getJobClass()))
                .build();
    }

    @Override
    public Set<KeyEntry> getTriggerKeys(String groupPrefix) throws SchedulerException {
        return _scheduler.getTriggerKeys(groupPrefix == null
                ? GroupMatcher.anyTriggerGroup()
                : GroupMatcher.triggerGroupStartsWith(groupPrefix))
                .stream().map(Utils::keyEntry)
                .collect(Collectors.toSet());
    }

    @Override
    public TriggerEntry getTrigger(KeyEntry triggerKey) throws SchedulerException {
        TriggerKey key = triggerKey(triggerKey);
        return triggerEntry(_scheduler.getTrigger(key), _scheduler.getTriggerState(key));
    }

    public static TriggerEntry triggerEntry(Trigger trigger, Trigger.TriggerState state) {
        TriggerEntry.TriggerEntryBuilder builder = TriggerEntry.builder()
                .key(keyEntry(trigger.getKey()))
                .job(keyEntry(trigger.getJobKey()))
                .jobDataMap(jobDataMap(trigger.getJobDataMap()))
                .description(trigger.getDescription())
                .calendar(trigger.getCalendarName())
                .priority(trigger.getPriority())
                .mayFireAgain(trigger.mayFireAgain())
                .startTime(toInstant(trigger.getStartTime()))
                .endTime(toInstant(trigger.getEndTime()))
                .nextFireTime(toInstant(trigger.getNextFireTime()))
                .previousFireTime(toInstant(trigger.getPreviousFireTime()))
                .finalFireTime(toInstant(trigger.getFinalFireTime()))
                .misfireInstruction(trigger.getMisfireInstruction())
                .state(state == null ? null : state.name());
        if (trigger instanceof CronTrigger cron) {
            builder.scheduleType("CRON")
                    .cronExpression(cron.getCronExpression())
                    .timeZone(cron.getTimeZone() == null ? null : cron.getTimeZone().getID());
        } else if (trigger instanceof SimpleTrigger simple) {
            builder.scheduleType("SIMPLE")
                    .repeatInterval(simple.getRepeatInterval())
                    .repeatCount(simple.getRepeatCount())
                    .timesTriggered(simple.getTimesTriggered());
        } else if (trigger instanceof CalendarIntervalTrigger calendar) {
            builder.scheduleType("CALENDAR")
                    .repeatIntervalValue(calendar.getRepeatInterval())
                    .repeatIntervalUnit(calendar.getRepeatIntervalUnit().name())
                    .timesTriggered(calendar.getTimesTriggered())
                    .timeZone(calendar.getTimeZone() == null ? null : calendar.getTimeZone().getID());
        } else {
            builder.scheduleType("OTHER");
        }
        return builder.build();
    }

    /** A running job, for the API. */
    static JobExecution jobExecution(JobExecutionContext job) {
        return JobExecution.builder()
                .trigger(job.getTrigger() == null ? null : triggerEntry(job.getTrigger(), null))
                .recovering(job.isRecovering())
                .recoveringTriggerKey(job.isRecovering() ? keyEntry(job.getRecoveringTriggerKey()) : null)
                .refireCount(job.getRefireCount())
                .mergedJobDataMap(jobDataMap(job.getMergedJobDataMap()))
                .jobDetail(jobEntry(job.getJobDetail()))
                .jobInstance(String.valueOf(job.getJobInstance()))
                .fireTime(toInstant(job.getFireTime()))
                .scheduledFireTime(toInstant(job.getScheduledFireTime()))
                .previousFireTime(toInstant(job.getPreviousFireTime()))
                .nextFireTime(toInstant(job.getNextFireTime()))
                .fireInstanceId(job.getFireInstanceId())
                .result(job.getResult() == null ? null : String.valueOf(job.getResult()))
                .jobRunTime(job.getJobRunTime() >= 0
                        ? Duration.ofMillis(job.getJobRunTime())
                        : Duration.between(job.getFireTime().toInstant(), Instant.now()))
                .build();
    }

    @Override
    public List<JobExecution> getCurrentlyExecutingJobs() throws SchedulerException {
        return _scheduler.getCurrentlyExecutingJobs().stream()
                .map(ScheduleManager::jobExecution)
                .collect(Collectors.toList());
    }

    @Override
    public void addJob(JobDetail jobDetail, boolean replace, boolean storeNonDurableWhileAwaitingScheduling) throws SchedulerException {
        _scheduler.addJob(jobDetail, replace, storeNonDurableWhileAwaitingScheduling);
    }

    @Override
    public boolean deleteJobs(Set<KeyEntry> jobKeys) throws SchedulerException {
        return _scheduler.deleteJobs(jobKeys.stream().map(Utils::jobKey).collect(Collectors.toList()));
    }

    @Override
    public boolean interrupt(KeyEntry jobKey) throws SchedulerException {
        return _scheduler.interrupt(jobKey(jobKey));
    }

    @Override
    public void pauseJobs(Set<KeyEntry> jobKeys) throws SchedulerException {
        for (KeyEntry jobKey : jobKeys) {
            _scheduler.pauseJob(jobKey(jobKey));
        }
    }

    @Override
    public void resumeJobs(Set<KeyEntry> jobKeys) throws SchedulerException {
        for (KeyEntry jobKey : jobKeys) {
            _scheduler.resumeJob(jobKey(jobKey));
        }
    }

    @Override
    public void pauseTriggers(Set<KeyEntry> triggerKeys) throws SchedulerException {
        for (KeyEntry triggerKey : triggerKeys) {
            _scheduler.pauseTrigger(triggerKey(triggerKey));
        }
    }

    @Override
    public void resumeTriggers(Set<KeyEntry> triggerKeys) throws SchedulerException {
        for (KeyEntry triggerKey : triggerKeys) {
            _scheduler.resumeTrigger(triggerKey(triggerKey));
        }
    }

    @Override
    public boolean unscheduleJobs(Set<KeyEntry> triggerKeys) throws SchedulerException {
        return _scheduler.unscheduleJobs(triggerKeys.stream().map(Utils::triggerKey).collect(Collectors.toList()));
    }

    @Override
    public void resetTriggerFromErrorState(KeyEntry triggerKey) throws SchedulerException {
        _scheduler.resetTriggerFromErrorState(triggerKey(triggerKey));
    }

    @Override
    public void triggerJob(KeyEntry jobKey, Map<String, String> jobDataMap) throws SchedulerException {
        if (jobDataMap == null || jobDataMap.isEmpty()) {
            _scheduler.triggerJob(jobKey(jobKey));
        } else {
            _scheduler.triggerJob(jobKey(jobKey), new JobDataMap(jobDataMap));
        }
    }

    @Override
    public Instant scheduleJob(Trigger trigger) throws SchedulerException {
        return toInstant(_scheduler.scheduleJob(trigger));
    }

    @Override
    public Instant rescheduleTrigger(Trigger trigger) throws SchedulerException {
        return TriggerUpdates.replace(_scheduler, trigger);
    }

    @Override
    public Instant updateTriggerData(KeyEntry triggerKey, KeyEntry jobKey, String description,
                                     Map<String, String> jobDataMap) throws SchedulerException {
        return TriggerUpdates.replaceData(_scheduler, triggerKey(triggerKey), jobKey(jobKey), description, jobDataMap);
    }

    @Override
    public List<HistoryEntry> getHistory(int limit) throws SQLException {
        try (Connection conn = org.quartz.utils.DBConnectionManager.getInstance().getConnection("myDS")) {
            return PersistentTriggerHistoryPlugin.readHistory(conn, limit);
        }
    }

    public void start(ConfigData config, Stack<ShutdownAction> shutdownActions) throws SchedulerException {
        LOG.debug("starting scheduler");
        Utils.set(_scheduler, ScriptManagerMBean.KEY, scriptManagerName);
        Utils.set(_scheduler, ScheduleManagerMBean.KEY, scheduleManagerName);
        Utils.set(_scheduler, StreamerMBean.KEY, streamerName);
        Utils.set(_scheduler, StateStoreMBean.KEY, stateStoreName);
        Utils.set(_scheduler, ChatManagerMBean.KEY, chatManagerName);
        Utils.set(_scheduler, DiscordManagerMBean.KEY, discordManagerName);
        Utils.set(_scheduler, Config.KEY, config);
        SchedulerEvents.GLOBAL.attach(_scheduler);
        shutdownActions.add(this::shutdown);
        _scheduler.start();
    }

    /** Lets running jobs finish, but waits for them no longer than {@link #SHUTDOWN_WAIT}. */
    private void shutdown() throws InterruptedException {
        Thread waiting = Thread.ofPlatform().daemon().name("scheduler-shutdown").start(() -> {
            try {
                _scheduler.shutdown(true);
            } catch (SchedulerException ex) {
                LOG.warn("Could not shut down the scheduler", ex);
            }
        });
        waiting.join(SHUTDOWN_WAIT);
        if (waiting.isAlive()) {
            // Quartz ignores shutdown(false) while shutdown(true) is under way. The jobs end when the process exits.
            LOG.warn("Jobs still running after {}; not waiting for them", SHUTDOWN_WAIT);
        }
    }
}

