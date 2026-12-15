package net.akaritakai.stream.script;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import javax.script.ScriptEngineManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The stringutils.js helpers every script gets. */
@Category(UnitTests.class)
public class ScriptStringUtilsTest {
    private static final ScriptManager MANAGER = new ScriptManager(
            new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());

    private static String output(String code) {
        TaskResult result = MANAGER.executeTask(TaskEntry.builder().name("strings-" + UUID.randomUUID()).group("test")
                .code(code).build(), Map.of());
        assertTrue("script failed: " + result.getException(), result.isSuccess());
        return result.getOutput();
    }

    private static String parsed(String title) {
        return output("JSON.stringify(parseTitleNumber('" + title + "'))");
    }

    @Test
    public void stripArticlesDropsALeadingArticle() {
        assertEquals("Matrix", output("stripArticles('  The Matrix ')"));
        assertEquals("Bug's Life", output("stripArticles(\"a Bug's Life\")"));
        assertEquals("American Tail", output("stripArticles('An American Tail')"));
        assertEquals("Theory of Everything", output("stripArticles('Theory of Everything')"));
    }

    @Test
    public void parseTitleNumberReadsTrailingDigitsAndRomanNumerals() {
        assertEquals("{\"title\":\"Rocky\",\"number\":1}", parsed("Rocky"));
        assertEquals("{\"title\":\"Rocky\",\"number\":4}", parsed("Rocky IV"));
        assertEquals("{\"title\":\"Toy Story\",\"number\":3}", parsed("Toy Story 3"));
        assertEquals("{\"title\":\"Final Fantasy\",\"number\":14}", parsed("Final Fantasy XIV"));
        assertEquals("{\"title\":\"2001\",\"number\":1}", parsed("2001"));
    }

    @Test
    public void interpolateExpandsVariablesAsJobParametersDo() {
        assertEquals("next: Rocky IV",
                output("localStorage.setItem('interp-title', 'Rocky IV'); interpolate('next: ${localStorage:interp-title}')"));
    }

    @Test
    public void interpolateReadsDurations() {
        assertEquals("300000", output("interpolate('${durationMillis:PT5M}')"));
    }

    @Test
    public void interpolateReadsEpochTimes() {
        long before = System.currentTimeMillis();
        long later = Long.parseLong(output("interpolate('${epochTime:PT5M}')")) - 300_000;
        assertTrue(later >= before && later <= System.currentTimeMillis());
        assertEquals("0", output("String(new Date(Number(interpolate('${epochTime:17:00}'))).getSeconds())"));
    }

    @Test
    public void interpolateSupportsTheOtherLookupsDefaultsNestingAndEscapes() {
        assertEquals(String.valueOf(java.time.Year.now().getValue()), output("interpolate('${date:yyyy}')"));
        assertEquals("a+b%26c", output("interpolate('${urlEncoder:a b&c}')"));
        assertEquals("fallback", output("interpolate('${localStorage:interp-missing:-fallback}')"));
        assertEquals("Rocky+II",
                output("localStorage.setItem('interp-nested', 'Rocky II'); interpolate('${urlEncoder:${localStorage:interp-nested}}')"));
        assertEquals("${literal}", output("interpolate('$${literal}')"));
        assertEquals("no references", output("interpolate('no references')"));
    }

    @Test
    public void interpolateGivesAJavaScriptString() {
        assertEquals("string", output("typeof interpolate('${date:yyyy}')"));
    }

    @Test
    public void interpolateThrowsAnErrorForAnUnresolvedReference() {
        String message = output("try { interpolate('${localStorage:interp-nope}'); 'no error' }"
                + " catch (e) { (e instanceof Error) + ' ' + e.message }");
        assertTrue(message, message.startsWith("true "));
        assertTrue(message, message.contains("interp-nope"));
        assertTrue(message, !message.contains("enableSubstitutionInVariables"));
    }

    @Test
    public void interpolateReadsBareReferencesFromAGivenMap() {
        assertEquals("Hello World", output("interpolate('Hello ${place}', {place: 'World'})"));
        assertEquals("3 cats in " + java.time.Year.now().getValue(),
                output("interpolate('${n} ${what} in ${date:yyyy}', {n: 3, what: 'cats'})"));
        assertEquals("Hi there", output("interpolate('Hi ${who:-there}', {})"));
        assertEquals("Hi there", output("interpolate('Hi ${who:-there}', {who: null})"));
        assertEquals("a+b", output("interpolate('${urlEncoder:${q}}', {q: 'a b'})"));
        assertEquals("${place}", output("interpolate('$${place}', {place: 'World'})"));
    }

    @Test
    public void interpolateReadsBareReferencesFromTheJobData() {
        TaskResult result = MANAGER.executeTask(TaskEntry.builder().name("strings-" + UUID.randomUUID()).group("test")
                .code("interpolate('Now showing ${show}, episode ${episode}', job)").build(),
                Map.of("show", "Rocky", "episode", 4));
        assertTrue("script failed: " + result.getException(), result.isSuccess());
        assertEquals("Now showing Rocky, episode 4", result.getOutput());
    }

    @Test
    public void interpolateDoesNotExpandReferencesInsideMapValues() {
        assertEquals("${date:yyyy}", output("interpolate('${v}', {v: '${date:yyyy}'})"));
    }

    @Test
    public void withoutAMapABareReferenceIsAnError() {
        String message = output("try { interpolate('Hello ${place}'); 'no error' } catch (e) { 'Error: ' + e.message }");
        assertTrue(message, message.startsWith("Error: ") && message.contains("place"));
        message = output("try { interpolate('Hello ${place}', {other: 1}); 'no error' } catch (e) { 'Error: ' + e.message }");
        assertTrue(message, message.startsWith("Error: ") && message.contains("place"));
    }

    @Test
    public void interpolateDoesNotOfferOtherLookups() {
        assertEquals("error", output("try { interpolate('${env:PATH}'); 'no error' } catch (e) { 'error' }"));
        assertEquals("error", output("try { interpolate('${env:PATH}', {}); 'no error' } catch (e) { 'error' }"));
        // An unknown lookup name is never looked for among the values either.
        assertEquals("error",
                output("try { interpolate('${env:PATH}', {'env:PATH': 'x'}); 'no error' } catch (e) { 'error' }"));
    }

    @Test
    public void theHelpersAreThereInEveryRun() {
        assertEquals("function function function",
                output("typeof stripArticles + ' ' + typeof parseTitleNumber + ' ' + typeof interpolate"));
        assertEquals("function function function",
                output("typeof stripArticles + ' ' + typeof parseTitleNumber + ' ' + typeof interpolate"));
    }
}
