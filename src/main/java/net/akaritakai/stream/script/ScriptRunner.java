package net.akaritakai.stream.script;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import net.akaritakai.stream.json.ExceptionConverter;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Runs scripts on their own threads, as a long one on a Vert.x worker holds up the requests queued behind it,
 * and stops those that outlast their timeout.
 */
public final class ScriptRunner {
    private static final AtomicInteger THREADS = new AtomicInteger();

    private final Vertx _vertx;
    private final ExecutorService _threads = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "script-" + THREADS.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });

    public ScriptRunner(Vertx vertx) {
        _vertx = vertx;
    }

    /**
     * @param timeout null for no limit. A script in a Java call that ignores interrupts ends when the call returns.
     * @return the script's result once it has ended, with an error saying so if it timed out
     */
    public Future<TaskResult> run(Supplier<TaskResult> script, Duration timeout) {
        CompletableFuture<TaskResult> ended = new CompletableFuture<>();
        Timeout limit = timeout == null ? null : new Timeout(timeout);
        java.util.concurrent.Future<?> running = _threads.submit(() -> {
            try {
                ended.complete(limit == null ? script.get() : limit.run(script));
            } catch (Throwable e) {
                ended.completeExceptionally(e);
            }
        });
        if (limit != null) {
            long timer = _vertx.setTimer(timeout.toMillis(), id -> {
                limit.expired = true;
                running.cancel(true); // wakes a script that is waiting
            });
            ended.whenComplete((result, error) -> _vertx.cancelTimer(timer));
        }
        return Future.fromCompletionStage(ended, _vertx.getOrCreateContext());
    }

    /** Has Rhino check regularly, while a script runs, whether its time is up. */
    private static final class Timeout extends ContextFactory {
        private static final int INSTRUCTIONS_BETWEEN_CHECKS = 1000;

        private final Duration timeout;
        volatile boolean expired;

        Timeout(Duration timeout) {
            this.timeout = timeout;
        }

        TaskResult run(Supplier<TaskResult> script) {
            TaskResult result;
            // The script engine uses the context its thread is already in, rather than making its own.
            try (Context ignored = enterContext()) {
                result = script.get();
            }
            if (!expired || result.isSuccess()) {
                return result;
            }
            String seconds = String.valueOf(timeout.toMillis() / 1000.0).replaceFirst("\\.0$", "");
            return result.toBuilder()
                    .exception(ExceptionConverter.INSTANCE.convert(
                            new TimeoutException("Timed out after " + seconds + " s")))
                    .build();
        }

        @Override
        protected void onContextCreated(Context context) {
            context.setLanguageVersion(Context.VERSION_ES6); // as the script engine's own contexts
            context.setGenerateObserverCount(true);
            context.setInstructionObserverThreshold(INSTRUCTIONS_BETWEEN_CHECKS);
        }

        @Override
        protected boolean hasFeature(Context context, int feature) {
            return feature == Context.FEATURE_INTEGER_WITHOUT_DECIMAL_PLACE // as the script engine's own contexts
                    || super.hasFeature(context, feature);
        }

        @Override
        protected void observeInstructionCount(Context context, int instructions) {
            if (expired) {
                throw new TimedOut();
            }
        }
    }

    /** An Error, which scripts can't catch. */
    private static final class TimedOut extends Error {
        TimedOut() {
            super("Timed out");
        }
    }
}
