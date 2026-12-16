package net.akaritakai.stream.script;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import net.akaritakai.stream.json.ExceptionConverter;
import net.akaritakai.stream.models.quartz.TaskResult;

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
        StoppableRun limit = timeout == null ? null : new StoppableRun();
        _threads.execute(() -> {
            try {
                ended.complete(limit == null ? script.get() : runWithLimit(limit, script, timeout));
            } catch (Throwable e) {
                ended.completeExceptionally(e);
            }
        });
        if (limit != null) {
            long timer = _vertx.setTimer(timeout.toMillis(), id -> limit.stop());
            ended.whenComplete((result, error) -> _vertx.cancelTimer(timer));
        }
        return Future.fromCompletionStage(ended, _vertx.getOrCreateContext());
    }

    private static TaskResult runWithLimit(StoppableRun limit, Supplier<TaskResult> script, Duration timeout) {
        TaskResult result = limit.run(script);
        if (!limit.isStopped() || result.isSuccess()) {
            return result;
        }
        String seconds = String.valueOf(timeout.toMillis() / 1000.0).replaceFirst("\\.0$", "");
        return result.toBuilder()
                .exception(ExceptionConverter.INSTANCE.convert(
                        new TimeoutException("Timed out after " + seconds + " s")))
                .build();
    }
}
