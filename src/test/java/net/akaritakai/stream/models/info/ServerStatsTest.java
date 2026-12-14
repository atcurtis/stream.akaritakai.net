package net.akaritakai.stream.models.info;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Sets;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.Set;
import java.util.stream.LongStream;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ServerStatsTest {
    @Test
    public void sampleReadsTheRunningJvm() {
        ServerStats s = ServerStats.sample("1.2.3");
        assertTrue(s.heapUsed() > 0);
        assertTrue(s.heapMax() == -1 || s.heapMax() >= s.heapUsed());
        assertTrue(s.nonHeapUsed() > 0);
        assertTrue(s.threads() > 0);
        assertTrue(s.gcCount() >= 0 && s.gcTimeMs() >= 0);
        assertTrue(s.uptimeMs() > 0);
        assertEquals("1.2.3", s.version());
    }

    @Test
    public void sumNonNegativeSkipsUnavailableValues() {
        assertEquals(7, ServerStats.sumNonNegative(LongStream.of(3, -1, 4)));
        assertEquals(0, ServerStats.sumNonNegative(LongStream.of(-1)));
    }

    @Test
    public void serializesToTheWireFieldNames() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.readTree(mapper.writeValueAsString(new ServerStats(1, -1, 2, 3, 4, 5, 6, null)));
        assertEquals(Set.of("heapUsed", "heapMax", "nonHeapUsed", "threads", "gcCount", "gcTimeMs",
                "uptimeMs", "version"), Sets.newHashSet(json.fieldNames()));
        assertEquals(-1, json.get("heapMax").asLong());
        assertTrue(json.get("version").isNull());
    }
}
