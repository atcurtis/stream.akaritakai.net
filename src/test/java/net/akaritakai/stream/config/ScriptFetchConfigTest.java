package net.akaritakai.stream.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.List;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ScriptFetchConfigTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    public void settingsLeftOutTakeTheirDefaults() throws Exception {
        ConfigData config = MAPPER.readValue(
                "{\"scriptFetch\": {\"allowlist\": [\"https://api.example.com\"], \"maxRedirects\": 2}}", ConfigData.class);
        ScriptFetchConfig fetch = config.getScriptFetch();
        assertEquals(List.of("https://api.example.com"), fetch.getAllowlist());
        assertEquals(2, fetch.getMaxRedirects());
        assertEquals(10_000, fetch.getConnectTimeoutMs());
        assertEquals(30_000, fetch.getTimeoutMs());
        assertEquals(5L * 1024 * 1024, fetch.getMaxResponseBytes());
    }

    @Test
    public void noScriptFetchMeansNothingIsAllowed() throws Exception {
        assertNull(MAPPER.readValue("{}", ConfigData.class).getScriptFetch());
        assertEquals(List.of(), ScriptFetchConfig.NONE.getAllowlist());
        assertEquals(5, ScriptFetchConfig.NONE.getMaxRedirects());
    }
}
