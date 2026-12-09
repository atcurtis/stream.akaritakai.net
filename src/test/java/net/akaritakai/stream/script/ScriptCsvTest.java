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

import static org.junit.Assert.*;

/** Scripts' CSV.parse and CSV.stringify. */
@Category(UnitTests.class)
public class ScriptCsvTest {
    private static final ScriptManager MANAGER = new ScriptManager(
            new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());

    private static TaskResult run(String code) {
        return MANAGER.executeTask(TaskEntry.builder().name("csv-" + UUID.randomUUID()).group("test")
                .code(code).build(), Map.of());
    }

    private static String output(String code) {
        TaskResult result = run(code);
        assertTrue("script failed: " + result.getException(), result.isSuccess());
        return result.getOutput();
    }

    /** JSON of CSV.parse(text, options), text being a JavaScript string literal. */
    private static String parsed(String text, String options) {
        return output("JSON.stringify(CSV.parse(" + text + (options == null ? "" : ", " + options) + "))");
    }

    /** CSV.stringify(rows, options), as JSON so line breaks are visible. */
    private static String formatted(String rows, String options) {
        return output("JSON.stringify(CSV.stringify(" + rows + (options == null ? "" : ", " + options) + "))");
    }

    private static String error(String code) {
        TaskResult result = run(code);
        assertFalse("should have failed, but returned " + result.getOutput(), result.isSuccess());
        return result.getException().getMessage();
    }

    @Test
    public void parsesRowsOfStrings() {
        assertEquals("[[\"a\",\"b\",\"c\"],[\"1\",\"2\",\"3\"]]", parsed("'a,b,c\\n1,2,3'", null));
        assertEquals("true", output("typeof CSV.parse('a')[0][0] === 'string' && Array.isArray(CSV.parse('a'))"));
    }

    @Test
    public void quotedFieldsMayHoldDelimitersQuotesAndLineBreaks() {
        assertEquals("[[\"a,b\",\"say \\\"hi\\\"\",\"two\\nlines\"],[\"x\",\"\",\"z\"]]",
                parsed("'\"a,b\",\"say \"\"hi\"\"\",\"two\\nlines\"\\nx,\"\",z'", null));
    }

    @Test
    public void anyLineEndingWorksAndAFinalOneAddsNoRow() {
        assertEquals("[[\"a\",\"b\"],[\"c\",\"d\"],[\"e\",\"f\"]]", parsed("'a,b\\r\\nc,d\\re,f\\r\\n'", null));
        assertEquals("[[\"a\"]]", parsed("'a\\n'", null));
    }

    @Test
    public void aLeadingBomIsDropped() {
        assertEquals("[[\"a\",\"b\"]]", parsed("'\\uFEFFa,b'", null));
    }

    @Test
    public void emptyFieldsAndEmptyInput() {
        assertEquals("[[\"\",\"\",\"\"]]", parsed("',,'", null));
        assertEquals("[]", parsed("''", null));
    }

    @Test
    public void emptyLinesAreSkippedUnlessAsked() {
        assertEquals("[[\"a\"],[\"b\"]]", parsed("'a\\n\\nb'", null));
        assertEquals("[[\"a\"],[\"\"],[\"b\"]]", parsed("'a\\n\\nb'", "{skipEmptyLines: false}"));
    }

    @Test
    public void otherDelimitersAndQuotes() {
        assertEquals("[[\"a\",\"b;c\"]]", parsed("\"a;'b;c'\"", "{delimiter: ';', quote: \"'\"}"));
        assertEquals("[[\"a\",\"b,c\"]]", parsed("'a\\tb,c'", "{delimiter: '\\t'}"));
    }

    @Test
    public void headerRowsTurnRowsIntoObjects() {
        assertEquals("[{\"name\":\"Ann\",\"age\":\"30\"},{\"name\":\"Bob\",\"age\":\"\"}]",
                parsed("'name,age\\nAnn,30\\nBob'", "{header: true}"));
        assertEquals("[]", parsed("'name,age'", "{header: true}"));
    }

    @Test
    public void malformedInputNamesTheLine() {
        String message = error("CSV.parse('a,b\\nc,\"d')");
        assertTrue(message, message.contains("unterminated quoted field") && message.contains("line 2"));
        message = error("CSV.parse('a,\"b\"c')");
        assertTrue(message, message.contains("unexpected character after the closing quote on line 1"));
        assertTrue(output("try { CSV.parse('\"x'); 'no error' } catch (e) { e.name + ' ' + (e instanceof Error) }")
                .equals("Error true"));
    }

    @Test
    public void writesArraysQuotingWhenNeeded() {
        assertEquals("\"a,b\\n1,2\"", formatted("[['a', 'b'], [1, 2]]", null));
        // Commons CSV also quotes a field with a leading or trailing space, so readers that trim keep it.
        assertEquals("\"\\\"x,y\\\",\\\"say \\\"\\\"hi\\\"\\\"\\\",\\\"two\\nlines\\\",\\\" plain \\\"\"",
                formatted("[['x,y', 'say \"hi\"', 'two\\nlines', ' plain ']]", null));
        assertEquals("\"a,,,true\"", formatted("[['a', null, undefined, true]]", null));
    }

    @Test
    public void writesObjectsWithAHeader() {
        assertEquals("\"name,age\\nAnn,30\\nBob,\"", formatted("[{name: 'Ann', age: 30}, {name: 'Bob'}]", null));
        assertEquals("\"age,name\\n30,Ann\"", formatted("[{name: 'Ann', age: 30}]", "{columns: ['age', 'name']}"));
        assertEquals("\"Ann,30\"", formatted("[{name: 'Ann', age: 30}]", "{header: false}"));
        assertEquals("\"x,y\\n1,2\"", formatted("[[1, 2]]", "{columns: ['x', 'y']}"));
    }

    @Test
    public void otherDelimitersQuotesAndNewlinesWhenWriting() {
        assertEquals("\"a;'b;c'\\r\\nd;e\"",
                formatted("[['a', 'b;c'], ['d', 'e']]", "{delimiter: ';', quote: \"'\", newline: '\\r\\n'}"));
    }

    @Test
    public void roundTrips() {
        assertEquals("true", output("var rows = [['a', 'b,c', 'd\"e'], ['line\\nbreak', '', ' x ']];"
                + "JSON.stringify(CSV.parse(CSV.stringify(rows), {skipEmptyLines: false})) === JSON.stringify(rows)"));
    }

    @Test
    public void badOptionsAreTypeErrors() {
        assertEquals("TypeError", output("try { CSV.parse('a', {delimiter: ';;'}); } catch (e) { e.name }"));
        assertEquals("TypeError", output("try { CSV.parse('a', {delimiter: '\"'}); } catch (e) { e.name }"));
        assertEquals("TypeError", output("try { CSV.stringify([['a']], {quote: ''}); } catch (e) { e.name }"));
        assertEquals("TypeError", output("try { CSV.stringify('a,b'); } catch (e) { e.name }"));
    }
}
