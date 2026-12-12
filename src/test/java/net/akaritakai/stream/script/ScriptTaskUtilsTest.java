package net.akaritakai.stream.script;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.script.ScriptEngineManager;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Assume;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** The taskutils.js helpers every script gets. */
@Category(UnitTests.class)
public class ScriptTaskUtilsTest {
    private static final ScriptManager MANAGER = new ScriptManager(
            new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());
    private static final DateTimeFormatter HH_MM_SS = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static JsonNode run(String code) throws Exception {
        TaskResult result = MANAGER.executeTask(TaskEntry.builder().name("tasks-" + UUID.randomUUID()).group("test")
                .code(code).build(), Map.of());
        assertTrue("script failed: " + result.getException(), result.isSuccess());
        return new ObjectMapper().readTree(result.getOutput());
    }

    /** The time of day seconds from now, as "HH:MM:SS" (in the JVM's zone, which is the scripts' zone too). */
    private static String inSeconds(long seconds) {
        return LocalTime.now().plusSeconds(seconds).format(HH_MM_SS);
    }

    @Test
    public void waitsUntilTheTimeCallingBackAsItGoes() throws Exception {
        Assume.assumeTrue("not across midnight", LocalTime.now().isBefore(LocalTime.of(23, 59, 50)));
        LocalTime target = LocalTime.now().plusSeconds(2).withNano(0);
        long targetMs = target.atDate(LocalDate.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        JsonNode result = run("var ticks = 0;\n"
                + "waitUntilTimeOfDay('" + target.format(HH_MM_SS) + "', function (ms) { ticks++; }, 200);\n"
                + "JSON.stringify({end: Date.now(), ticks: ticks})");
        long late = result.get("end").asLong() - targetMs;
        assertTrue("ended " + late + " ms after the target", late >= 0 && late < 500);
        assertTrue("ticked " + result.get("ticks"), result.get("ticks").asInt() >= 2);
    }

    @Test
    public void aCallbackReturningFalseStopsTheWaitAtOnce() throws Exception {
        JsonNode result = run("var t0 = Date.now(), first = null;\n"
                + "waitUntilTimeOfDay('" + inSeconds(3600) + "', function (ms) { first = ms; return false; });\n"
                + "JSON.stringify({elapsed: Date.now() - t0, first: first})");
        assertTrue("waited " + result.get("elapsed"), result.get("elapsed").asLong() < 1000);
        assertTrue("first remaining " + result.get("first"), result.get("first").asLong() > 0);
    }

    @Test
    public void aTimeAlreadyPastMeansTomorrow() throws Exception {
        JsonNode result = run("var first = null;\n"
                + "waitUntilTimeOfDay('" + inSeconds(-3600) + "', function (ms) { first = ms; return false; });\n"
                + "JSON.stringify({first: first})");
        // About 23 hours away.
        long hours = result.get("first").asLong() / 3_600_000;
        assertEquals(22, hours, 1);
    }

    @Test
    public void theHelperIsThereInEveryRun() throws Exception {
        assertEquals("function", run("JSON.stringify(typeof waitUntilTimeOfDay)").asText());
    }
}
