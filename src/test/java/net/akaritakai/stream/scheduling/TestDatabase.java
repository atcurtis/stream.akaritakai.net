package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.config.GlobalNames;
import org.quartz.Scheduler;

import java.io.File;

/**
 * One scheduler for the whole test JVM, on a temporary SQLite file. Quartz registers the data source
 * globally as "myDS", which the stores also use, so tests must share it and use unique names.
 */
public final class TestDatabase {
    private static Scheduler scheduler;

    private TestDatabase() {
    }

    public static synchronized Scheduler scheduler() throws Exception {
        if (scheduler == null) {
            File file = File.createTempFile("stream-test-", ".db");
            file.deleteOnExit();
            scheduler = ScheduleManager.createFactory(GlobalNames.jdbcUrl(file.getAbsolutePath()), "TestScheduler", false)
                    .getScheduler();
        }
        return scheduler;
    }
}
