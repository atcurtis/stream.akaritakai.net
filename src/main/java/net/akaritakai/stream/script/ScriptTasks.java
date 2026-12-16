package net.akaritakai.stream.script;

import org.mozilla.javascript.Context;

/** What taskutils.js needs from Java, which scripts can't name themselves. */
public final class ScriptTasks {
    /** Interrupting the job, or the Script tab's timeout, wakes this. */
    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    /** Runs the callbacks of settled promises, and those that they settle in turn. */
    public void processMicrotasks() {
        Context.getCurrentContext().processMicrotasks();
    }
}
