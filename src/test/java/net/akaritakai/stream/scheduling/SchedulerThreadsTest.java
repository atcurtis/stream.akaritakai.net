package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** How many jobs the server runs at once: the config's schedulerThreads, at least 4. */
@Category(UnitTests.class)
public class SchedulerThreadsTest {
    private static int threads(String json) throws Exception {
        return ScheduleManager.threadCount(new ObjectMapper().readValue(json, ConfigData.class));
    }

    @Test
    public void isFourByDefault() throws Exception {
        assertEquals(4, threads("{}"));
    }

    @Test
    public void isTheConfiguredNumber() throws Exception {
        assertEquals(4, threads("{\"schedulerThreads\": 4}"));
        assertEquals(12, threads("{\"schedulerThreads\": 12}"));
    }

    @Test
    public void isNeverLessThanFour() throws Exception {
        assertEquals(4, threads("{\"schedulerThreads\": 3}"));
        assertEquals(4, threads("{\"schedulerThreads\": 0}"));
        assertEquals(4, threads("{\"schedulerThreads\": -1}"));
    }
}
