package net.akaritakai.stream.scheduling;

import static net.akaritakai.stream.config.GlobalNames.scriptManagerName;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import javax.management.StandardMBean;
import javax.script.ScriptEngineManager;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.scheduling.jobs.ScriptJob;
import net.akaritakai.stream.script.ScriptManager;
import net.akaritakai.stream.script.ScriptManagerMBean;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerBuilder;
import org.quartz.impl.matchers.KeyMatcher;
import org.quartz.listeners.JobListenerSupport;

/** Interrupting a job that runs a script stops the script. */
@Category(UnitTests.class)
public class ScriptJobInterruptTest {
    /** Saved scripts, by name. */
    private static final Map<String, String> SCRIPTS = new ConcurrentHashMap<>();
    /** The parameters each script ran with, by its name; the scripts here write to theirs. */
    private static final Map<String, List<Map<String, Object>>> RUNS = new ConcurrentHashMap<>();

    @BeforeClass
    @SuppressWarnings("unchecked")
    public static void registerScripts() throws Exception {
        ScriptManager manager = new ScriptManager(
                new ScriptEngineManager().getEngineByMimeType("application/javascript"));
        ScriptManagerMBean saved = (ScriptManagerMBean) Proxy.newProxyInstance(
                ScriptJobInterruptTest.class.getClassLoader(), new Class<?>[]{ScriptManagerMBean.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("loadTask")) {
                        return TaskEntry.builder().name((String) args[0]).group((String) args[1])
                                .code(SCRIPTS.get((String) args[0])).build();
                    }
                    if (method.getName().equals("executeTask")) {
                        RUNS.computeIfAbsent(((TaskEntry) args[0]).getName(), k -> new CopyOnWriteArrayList<>())
                                .add((Map<String, Object>) args[1]);
                    }
                    try {
                        return method.invoke(manager, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        ManagementFactory.getPlatformMBeanServer()
                .registerMBean(new StandardMBean(saved, ScriptManagerMBean.class), scriptManagerName);
    }

    @AfterClass
    public static void unregisterScripts() throws Exception {
        ManagementFactory.getPlatformMBeanServer().unregisterMBean(scriptManagerName);
    }

    /** One job running a script, in its own scheduler entry. */
    private static final class Running implements AutoCloseable {
        final Scheduler scheduler = TestDatabase.scheduler();
        final JobKey key;
        /** How each run ended; NONE when it succeeded. */
        final List<Object> endings = new CopyOnWriteArrayList<>();
        static final Object NONE = "succeeded";

        Running(String name, String code) throws Exception {
            key = JobKey.jobKey(name + "-" + System.nanoTime(), "test");
            SCRIPTS.put(key.getName(), code);
            scheduler.getListenerManager().addJobListener(new SchedulerRetryListener());
            scheduler.getListenerManager().addJobListener(new JobListenerSupport() {
                @Override
                public String getName() {
                    return key.getName();
                }

                @Override
                public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
                    endings.add(jobException == null ? NONE : jobException);
                }
            }, KeyMatcher.keyEquals(key));
            scheduler.addJob(JobBuilder.newJob(ScriptJob.class).withIdentity(key).storeDurably().build(), true);
            scheduler.start();
            trigger();
        }

        void trigger() throws Exception {
            scheduler.scheduleJob(TriggerBuilder.newTrigger().forJob(key).startNow()
                    .usingJobData("SchedulerRetryCount", "2").usingJobData("SchedulerRetryDelay", "500").build());
        }

        /** Waits until the script sets job parameter "started", then interrupts the job. */
        void interruptOnceStarted() throws Exception {
            await("the script to start", () -> !runs().isEmpty() && runs().getLast().get("started") != null);
            assertTrue("should be running", scheduler.interrupt(key));
        }

        List<Map<String, Object>> runs() {
            return RUNS.getOrDefault(key.getName(), List.of());
        }

        String awaitFailure() throws Exception {
            await("the job to end", () -> !endings.isEmpty());
            assertTrue("ended: " + endings, endings.getFirst() instanceof JobExecutionException);
            return ((JobExecutionException) endings.getFirst()).getMessage();
        }

        static void await(String what, BooleanSupplier condition) throws Exception {
            long deadline = System.currentTimeMillis() + 10_000;
            while (!condition.getAsBoolean()) {
                assertTrue("timed out waiting for " + what, System.currentTimeMillis() < deadline);
                Thread.sleep(20);
            }
        }

        @Override
        public void close() throws Exception {
            TestDatabase.deleteJob(key);
        }
    }

    @Test
    public void interruptingStopsAWaitingScript() throws Exception {
        try (Running job = new Running("waiting",
                "waitUntilTimeOfDay('00:00:00', function () { job.put('started', 'yes'); }, 60000);"
                        + " job.put('finished', 'yes')")) {
            job.interruptOnceStarted();

            assertEquals("Script " + job.key + " was interrupted", job.awaitFailure());
            assertNull(job.runs().getFirst().get("finished"));
        }
    }

    @Test
    public void interruptingStopsABusyScriptEvenIfItCatchesErrors() throws Exception {
        try (Running job = new Running("busy",
                "job.put('started', 'yes'); while (true) { try { while (true) {} } catch (e) {} }")) {
            job.interruptOnceStarted();

            assertEquals("Script " + job.key + " was interrupted", job.awaitFailure());
        }
    }

    @Test
    public void aWaitingScriptCanTidyUpInFinally() throws Exception {
        try (Running job = new Running("tidy",
                "try { job.put('started', 'yes'); java.lang.Thread.sleep(60000); }"
                        + " finally { job.put('tidied', 'yes'); }")) {
            job.interruptOnceStarted();
            job.awaitFailure();

            assertEquals("yes", job.runs().getFirst().get("tidied"));
        }
    }

    @Test
    public void anInterruptedJobIsNotRetriedButCanRunAgain() throws Exception {
        try (Running job = new Running("again",
                "if (job.get('quick') == null) { job.put('started', 'yes'); java.lang.Thread.sleep(60000); }")) {
            job.interruptOnceStarted();
            job.awaitFailure();
            Thread.sleep(2000); // long enough for a retry, at the 500 ms delay
            assertEquals("should not be retried", 1, job.endings.size());

            job.scheduler.scheduleJob(TriggerBuilder.newTrigger().forJob(job.key).usingJobData("quick", "yes")
                    .startNow().build());
            Running.await("the second run", () -> job.endings.size() > 1);
            assertEquals(Running.NONE, job.endings.get(1));
        }
    }

    @Test
    public void aScriptsOwnFailureIsStillReportedAndRetried() throws Exception {
        try (Running job = new Running("fails", "throw new Error('boom')")) {
            assertNotNull(job.awaitFailure());
            assertTrue(job.awaitFailure(), job.awaitFailure().contains("boom"));
            Running.await("both retries", () -> job.endings.size() == 3);
        }
    }
}
