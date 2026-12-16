package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(UnitTests.class)
public class JobParametersTest {

    private static final ZonedDateTime FIVE_PM = ZonedDateTime.of(2026, 7, 2, 17, 0, 0, 0, ZoneId.of("Asia/Tokyo"));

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

    /** What text expands to in a run due at 17:00 in Tokyo. */
    private String expandAtFivePm(String text) {
        Map<String, Object> data = new HashMap<>(Map.of("p", text));
        JobParameters.expand(data, () -> vars, new EpochTime(FIVE_PM.toInstant(), FIVE_PM.getZone()));
        return (String) data.get("p");
    }

    private static String millis(ZonedDateTime time) {
        return String.valueOf(time.toInstant().toEpochMilli());
    }

    @Test
    public void epochTimeReadsATimeOfDayFromWhenTheRunWasDue() {
        assertEquals(millis(FIVE_PM), expandAtFivePm("${epochTime:17:00}"));
        assertEquals(millis(FIVE_PM.plusSeconds(30)), expandAtFivePm("${epochTime:17:00:30}"));
        assertEquals(millis(FIVE_PM.plusDays(1).minusHours(8)), expandAtFivePm("${epochTime:9:00}"));
        assertEquals("<t:" + millis(FIVE_PM) + ">", expandAtFivePm("<t:${epochTime:17:00}>"));
    }

    @Test
    public void epochTimeReadsDurationsAndEpochMilliseconds() {
        long before = System.currentTimeMillis();
        long later = Long.parseLong(expandAtFivePm("${epochTime:PT5M}"));
        // A space keeps the minus sign from being read as the start of a default, ":-".
        long earlier = Long.parseLong(expandAtFivePm("${epochTime: -PT5M}"));
        long after = System.currentTimeMillis();
        assertTrue(later - 300_000 >= before && later - 300_000 <= after);
        assertTrue(earlier + 300_000 >= before && earlier + 300_000 <= after);
        assertEquals("1700000000000", expandAtFivePm("${epochTime:1700000000000}"));
    }

    @Test
    public void epochTimeReadsAVariablesValue() {
        vars.put("showTime", "18:30");
        assertEquals(millis(FIVE_PM.plusMinutes(90)), expandAtFivePm("${epochTime:${localStorage:showTime}}"));
        assertEquals(millis(FIVE_PM.plusHours(2)), expandAtFivePm("${epochTime:${localStorage:nope:-19:00}}"));
    }

    @Test
    public void epochTimeRejectsWhatItCannotRead() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> expandAtFivePm("${epochTime:5 o'clock}"));
        assertTrue(e.getMessage(), e.getMessage().startsWith("Job parameter p: epochTime \"5 o'clock\" is not a"));
    }

    @Test
    public void durationMillisReadsIsoDurationsAndMilliseconds() {
        assertEquals("300000", expand("${durationMillis:PT5M}"));
        assertEquals("5400000", expand("${durationMillis:PT1H30M}"));
        assertEquals("1500", expand("${durationMillis: pt1.5s }"));
        assertEquals("86400000", expand("${durationMillis:P1D}"));
        assertEquals("25000", expand("${durationMillis:25000}"));
        // A space keeps the minus sign from being read as the start of a default, ":-".
        assertEquals("-300000", expand("${durationMillis: -PT5M}"));
    }

    @Test
    public void durationMillisReadsAVariablesValue() {
        vars.put("intro", "PT1M30S");
        assertEquals("90000", expand("${durationMillis:${localStorage:intro}}"));
        assertEquals("3000", expand("${durationMillis:${localStorage:nope:-PT3S}}"));
    }

    @Test
    public void durationMillisRejectsWhatItCannotRead() {
        for (String text : new String[]{"5 minutes", "17:00", "PT", "1.5", "P99999999999999D", "99999999999999999999"}) {
            IllegalArgumentException e = assertThrows(text, IllegalArgumentException.class,
                    () -> expand("${durationMillis:" + text + "}"));
            assertTrue(e.getMessage(), e.getMessage().startsWith(
                    "Job parameter p: durationMillis \"" + text + "\" is not a duration"));
        }
    }

    /** Only scripts' interpolate has the job lookup: a parameter can't refer to the job's other parameters. */
    @Test
    public void parametersCannotReferToEachOther() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> expand(Map.of("a", "x", "b", "${job:a}")));
        assertEquals("Job parameter b: Cannot resolve variable 'job:a'.", e.getMessage());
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
