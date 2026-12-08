package net.akaritakai.stream.script;

import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Where a script's {@code console} writes: its logger, numbered with the same sequence as its printed output.
 * The console API itself is the JavaScript in {@code console.js}, which wraps one of these per script run.
 */
public final class ScriptConsole {
    private final Logger log;
    private final AtomicInteger sequence;

    public ScriptConsole(Logger log, AtomicInteger sequence) {
        this.log = log;
        this.sequence = sequence;
    }

    /** Logs a finished message at "trace", "debug", "info", "warn" or "error" (anything else as info). */
    public void emit(String level, String message) {
        String number = String.format("%04d", sequence.incrementAndGet());
        switch (level) {
            case "trace" -> log.trace("[{}] {}", number, message);
            case "debug" -> log.debug("[{}] {}", number, message);
            case "warn" -> log.warn("[{}] {}", number, message);
            case "error" -> log.error("[{}] {}", number, message);
            default -> log.info("[{}] {}", number, message);
        }
    }

    /** A monotonic clock in milliseconds, for console.time. */
    public double now() {
        return System.nanoTime() / 1e6;
    }
}
