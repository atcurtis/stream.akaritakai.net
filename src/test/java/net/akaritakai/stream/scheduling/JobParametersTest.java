package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(UnitTests.class)
public class JobParametersTest {

    private final Map<String, Object> vars = new HashMap<>(Map.of(
            "nextEpisode", "Kuma EP 7", "count", 5L, "live", Boolean.TRUE, "tricky", "${localStorage:count}"));

    private Map<String, Object> expand(Map<String, Object> data) {
        Map<String, Object> copy = new HashMap<>(data);
        JobParameters.expand(copy, () -> vars);
        return copy;
    }

    private String expand(String value) {
        return (String) expand(Map.of("p", value)).get("p");
    }

    @Test
    public void localStorageReadsTheVariableStore() {
        assertEquals("Kuma EP 7", expand("${localStorage:nextEpisode}"));
        assertEquals("ep 5 live=true", expand("ep ${localStorage:count} live=${localStorage:live}"));
    }

    @Test
    public void lookupNamesIgnoreCase() {
        assertEquals("Kuma EP 7", expand("${localstorage:nextEpisode}"));
    }

    @Test
    public void aMissingVariableWithoutADefaultFails() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> expand(Map.of("streamName", "${localStorage:nope}")));
        assertTrue(e.getMessage(), e.getMessage().contains("streamName"));
        assertTrue(e.getMessage(), e.getMessage().contains("localStorage:nope"));
        assertTrue(e.getMessage(), e.getMessage().endsWith("Cannot resolve variable 'localStorage:nope'."));
    }

    @Test
    public void linefeedsSurviveExpansion() {
        assertEquals("Up next:\nKuma EP 7\n", expand("Up next:\n${localStorage:nextEpisode}\n"));
        assertEquals("a\r\nb", expand("a\r\nb"));
    }

    @Test
    public void aDefaultCoversAMissingVariable() {
        assertEquals("fallback", expand("${localStorage:nope:-fallback}"));
    }

    @Test
    public void dollarDollarIsALiteral() {
        assertEquals("${localStorage:nextEpisode}", expand("$${localStorage:nextEpisode}"));
    }

    @Test
    public void valuesAreNotExpandedAgain() {
        assertEquals("${localStorage:count}", expand("${localStorage:tricky}"));
    }

    @Test
    public void lookupsNest() {
        assertEquals("Kuma+EP+7", expand("${urlEncoder:${localStorage:nextEpisode}}"));
    }

    @Test
    public void theOtherLookups() {
        assertEquals("a b", expand("${urlDecoder:a%20b}"));
        assertEquals("aGVsbG8=", expand("${base64Encoder:hello}"));
        assertEquals("hello", expand("${base64Decoder:aGVsbG8=}"));
        String before = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        String got = expand("${date:yyyy-MM-dd}");
        String after = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        assertTrue(got, got.equals(before) || got.equals(after));
    }

    @Test
    public void unsafeLookupsAreNotAvailable() {
        String[] lookups = {"env:PATH", "sys:user.home", "java:version", "localhost:name",
                "properties:x.properties::k", "file:UTF-8:pom.xml", "dns:address|localhost",
                "url:UTF-8:http://localhost/", "script:javascript:1+1", "const:java.lang.Math.PI"};
        for (String lookup : lookups) {
            assertThrows(lookup, IllegalArgumentException.class, () -> expand("${" + lookup + "}"));
        }
    }

    @Test
    public void keysAndNonStringValuesAreLeftAlone() {
        Map<String, Object> out = expand(Map.of("${localStorage:count}", "x", "n", 42));
        assertEquals("x", out.get("${localStorage:count}"));
        assertEquals(42, out.get("n"));
    }

    @Test
    public void theStoreIsOnlyReadWhenNeeded() {
        Map<String, Object> data = new HashMap<>(Map.of("p", "plain ${date:yyyy}", "q", "no variables"));
        JobParameters.expand(data, () -> {
            throw new IllegalStateException("store read");
        });
        assertTrue((String) data.get("p"), ((String) data.get("p")).startsWith("plain "));
        assertEquals("no variables", data.get("q"));
    }
}
