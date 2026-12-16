package net.akaritakai.stream.script;

import net.akaritakai.stream.models.quartz.TaskResult;
import org.mozilla.javascript.Context;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * One run of a script that another thread can stop: a waiting script is woken by interrupting its thread, and
 * Rhino checks regularly, while a script runs, whether it has been stopped. A stopped script has a short time to
 * tidy up, such as in a finally block, before those checks end it. A script in a Java call that ignores interrupts
 * stops when the call returns.
 */
public final class StoppableRun extends ScriptContextFactory {
    private static final int INSTRUCTIONS_BETWEEN_CHECKS = 1000;
    private static final long TIDY_UP_NANOS = TimeUnit.SECONDS.toNanos(1);

    private volatile boolean stopped;
    /** When a stopped script's time to tidy up ends, by System.nanoTime(). Set before stopped is. */
    private volatile long tidyUpEnd;
    /** The thread running the script, or null when it isn't running. Guarded by this. */
    private Thread thread;

    /** Runs the script on this thread. */
    public TaskResult run(Supplier<TaskResult> script) {
        synchronized (this) {
            thread = Thread.currentThread();
            if (stopped) {
                tidyUpEnd = System.nanoTime(); // it has nothing to tidy up
                thread.interrupt();
            }
        }
        // The script manager uses the context its thread is already in, rather than making its own.
        try (Context ignored = enterContext()) {
            return script.get();
        } finally {
            synchronized (this) {
                thread = null;
                if (stopped) {
                    Thread.interrupted(); // not for whatever this thread does next
                }
            }
        }
    }

    /** Stops the script, or if it hasn't started yet, as soon as it does. */
    public synchronized void stop() {
        if (!stopped) {
            tidyUpEnd = System.nanoTime() + TIDY_UP_NANOS;
            stopped = true;
        }
        if (thread != null) {
            thread.interrupt();
        }
    }

    public boolean isStopped() {
        return stopped;
    }

    @Override
    protected void onContextCreated(Context context) {
        super.onContextCreated(context);
        context.setGenerateObserverCount(true);
        context.setInstructionObserverThreshold(INSTRUCTIONS_BETWEEN_CHECKS);
    }

    @Override
    protected void observeInstructionCount(Context context, int instructions) {
        // Not as soon as it's stopped: the count includes instructions from before that, so this may be called
        // when a woken script has only just begun to tidy up.
        if (stopped && System.nanoTime() - tidyUpEnd >= 0) {
            throw new Stopped();
        }
    }

    /** An Error, which scripts can't catch. */
    private static final class Stopped extends Error {
        Stopped() {
            super("Stopped");
        }
    }
}
