package net.akaritakai.stream.models.info;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.List;
import java.util.stream.LongStream;

/**
 * One sample of the server's JVM state, as the dashboard's Stream Status tab shows it. Sizes are in bytes;
 * heapMax is -1 when the heap has no limit. version is null when not running from a packaged build.
 */
public record ServerStats(long heapUsed, long heapMax, long nonHeapUsed, int threads, long gcCount, long gcTimeMs,
                          long uptimeMs, String version) {

    /** Reads the running JVM's standard management beans. */
    public static ServerStats sample(String version) {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
        return new ServerStats(
                memory.getHeapMemoryUsage().getUsed(),
                memory.getHeapMemoryUsage().getMax(),
                memory.getNonHeapMemoryUsage().getUsed(),
                ManagementFactory.getThreadMXBean().getThreadCount(),
                sumNonNegative(collectors.stream().mapToLong(GarbageCollectorMXBean::getCollectionCount)),
                sumNonNegative(collectors.stream().mapToLong(GarbageCollectorMXBean::getCollectionTime)),
                ManagementFactory.getRuntimeMXBean().getUptime(),
                version);
    }

    /** Sums the values, skipping the negative ones a collector reports when a figure is unavailable. */
    static long sumNonNegative(LongStream values) {
        return values.filter(value -> value >= 0).sum();
    }
}
