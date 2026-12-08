package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.VariableEntry;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class VariableCodecTest {

    @Test
    public void encodeNumberIntegral() {
        assertEquals(42L, VariableCodec.encode("number", "42"));
    }

    @Test
    public void encodeNumberDecimal() {
        assertEquals(1.5d, VariableCodec.encode("number", "1.5"));
    }

    @Test
    public void encodeBoolean() {
        assertEquals(Boolean.TRUE, VariableCodec.encode("boolean", "true"));
        assertEquals(Boolean.FALSE, VariableCodec.encode("boolean", "false"));
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("boolean", "yes"));
    }

    @Test
    public void encodeJsonKeepsText() {
        assertEquals("{\"a\":1}", VariableCodec.encode("json", "{\"a\":1}"));
    }

    @Test
    public void encodeRejectsBadJson() {
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("json", "{a:"));
    }

    @Test
    public void encodeRejectsBadNumber() {
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("number", "4x"));
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("number", "4d"));
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("number", "NaN"));
    }

    @Test
    public void encodeRejectsOther() {
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("other", "x"));
    }

    @Test
    public void describeString() {
        VariableEntry e = VariableCodec.describe("n", "hello");
        assertEquals("n", e.getName());
        assertEquals("string", e.getType());
        assertEquals("hello", e.getValue());
        assertTrue(e.isEditable());
    }

    @Test
    public void describeJsonString() {
        assertEquals("json", VariableCodec.describe("n", " [1,2] ").getType());
        assertEquals("string", VariableCodec.describe("n", "{not json").getType());
    }

    @Test
    public void describeLong() {
        VariableEntry e = VariableCodec.describe("n", 42L);
        assertEquals("number", e.getType());
        assertEquals("42", e.getValue());
    }

    @Test
    public void describeBoolean() {
        VariableEntry e = VariableCodec.describe("n", true);
        assertEquals("boolean", e.getType());
        assertEquals("true", e.getValue());
    }

    @Test
    public void describeOtherTypeIsReadOnly() {
        VariableEntry e = VariableCodec.describe("n", new HashMap<>(Map.of("a", 1)));
        assertEquals("other", e.getType());
        assertFalse(e.isEditable());
        assertNotNull(e.getValue());
    }

    @Test
    public void roundTripEachType() {
        Map<String, String> samples = Map.of("string", "x", "number", "7", "boolean", "true", "json", "{\"a\":[1]}");
        samples.forEach((type, text) ->
                assertEquals(type, VariableCodec.describe("n", VariableCodec.encode(type, text)).getType()));
    }

    @Test
    public void encodeRejectsJsonWithTrailingContentOrNoValue() {
        for (String bad : new String[] {"[1] junk", "{\"a\":1}}", "", "   ", "42", "\"text\""}) {
            assertThrows(bad, IllegalArgumentException.class, () -> VariableCodec.encode("json", bad));
        }
        assertEquals(" [1, 2] ", VariableCodec.encode("json", " [1, 2] "));
    }

    @Test
    public void encodeRejectsIntegerBeyondLongRange() {
        assertThrows(IllegalArgumentException.class, () -> VariableCodec.encode("number", "12345678901234567890"));
        assertEquals(Long.MAX_VALUE, VariableCodec.encode("number", String.valueOf(Long.MAX_VALUE)));
        assertEquals(1.0e20d, VariableCodec.encode("number", "1e20"));
    }

    @Test
    public void describeAllShowsUnreadableValueAsReadOnly() {
        Map.Entry<String, Object> broken = new java.util.AbstractMap.SimpleEntry<>("broken", null) {
            @Override
            public Object getValue() {
                throw new RuntimeException(new java.io.InvalidClassException("Old", "serialVersionUID changed"));
            }
        };
        java.util.List<VariableEntry> list = VariableCodec.describeAll(java.util.List.of(
                Map.entry("b.ok", (Object) "fine"), broken));
        assertEquals(2, list.size());
        assertEquals("b.ok", list.get(0).getName());
        VariableEntry bad = list.get(1);
        assertEquals("broken", bad.getName());
        assertEquals("other", bad.getType());
        assertFalse(bad.isEditable());
        assertTrue(bad.getValue(), bad.getValue().contains("serialVersionUID changed"));
    }
}
