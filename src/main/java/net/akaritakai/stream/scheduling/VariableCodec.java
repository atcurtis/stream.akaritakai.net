package net.akaritakai.stream.scheduling;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.models.quartz.VariableEntry;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Maps variable-store values to and from the typed text the dashboard edits:
 * string, number, boolean and json (kept as JSON text). Anything else is "other" and read-only.
 */
public final class VariableCodec {
    public static final String STRING = "string";
    public static final String NUMBER = "number";
    public static final String BOOLEAN = "boolean";
    public static final String JSON = "json";
    public static final String OTHER = "other";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private VariableCodec() {
    }

    public static VariableEntry describe(String name, Object value) {
        VariableEntry.VariableEntryBuilder builder = VariableEntry.builder().name(name).editable(true);
        if (value == null) {
            return builder.type(STRING).value("").build();
        }
        if (value instanceof String) {
            String text = (String) value;
            return builder.type(isJsonContainer(text) ? JSON : STRING).value(text).build();
        }
        if (value instanceof Long || value instanceof Integer || value instanceof Double
                || value instanceof Float || value instanceof BigDecimal) {
            return builder.type(NUMBER).value(value instanceof BigDecimal
                    ? ((BigDecimal) value).toPlainString() : String.valueOf(value)).build();
        }
        if (value instanceof Boolean) {
            return builder.type(BOOLEAN).value(String.valueOf(value)).build();
        }
        return builder.type(OTHER).value(String.valueOf(value)).editable(false).build();
    }

    /**
     * Describes every entry, sorted by name. A value that can't be read (e.g. its class changed since it
     * was stored) is listed read-only with the error, so one bad entry doesn't hide the rest; it can
     * still be deleted.
     */
    public static List<VariableEntry> describeAll(Iterable<Map.Entry<String, Object>> entries) {
        List<VariableEntry> list = new ArrayList<>();
        for (Map.Entry<String, Object> entry : entries) {
            Object value;
            try {
                value = entry.getValue();
            } catch (RuntimeException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                list.add(VariableEntry.builder().name(entry.getKey()).type(OTHER).editable(false)
                        .value("Unreadable: " + cause).build());
                continue;
            }
            list.add(describe(entry.getKey(), value));
        }
        list.sort(Comparator.comparing(VariableEntry::getName));
        return list;
    }

    /**
     * The value to store for text that replaces current: a number or boolean variable stays one when the
     * text parses as that type; anything else is stored as the text.
     */
    public static Object keepType(Object current, String text) {
        String type = current instanceof Boolean ? BOOLEAN : current instanceof Number ? NUMBER : null;
        if (type == null) {
            return text;
        }
        try {
            return encode(type, text);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    public static Object encode(String type, String text) {
        if (type == null) {
            throw new IllegalArgumentException("type cannot be null");
        }
        if (text == null) {
            throw new IllegalArgumentException("value cannot be null");
        }
        switch (type) {
            case STRING:
                return text;
            case NUMBER:
                return parseNumber(text.trim());
            case BOOLEAN:
                if ("true".equals(text.trim())) {
                    return Boolean.TRUE;
                }
                if ("false".equals(text.trim())) {
                    return Boolean.FALSE;
                }
                throw new IllegalArgumentException("Not a boolean (true/false): " + text);
            case JSON:
                JsonNode node;
                try {
                    node = MAPPER.readTree(text);
                } catch (JsonProcessingException e) {
                    throw new IllegalArgumentException("Not valid JSON: " + e.getOriginalMessage(), e);
                }
                if (node == null || !node.isContainerNode()) {
                    throw new IllegalArgumentException("JSON value must be an object or array: " + text);
                }
                return text;
            default:
                throw new IllegalArgumentException("Cannot set a value of type: " + type);
        }
    }

    private static final java.util.regex.Pattern NUMBER_PATTERN =
            java.util.regex.Pattern.compile("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?");

    private static Object parseNumber(String text) {
        if (!NUMBER_PATTERN.matcher(text).matches()) {
            throw new IllegalArgumentException("Not a number: " + text);
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException notLong) {
            if (text.matches("-?\\d+")) {
                throw new IllegalArgumentException("Whole number out of range: " + text);
            }
            try {
                double d = Double.parseDouble(text);
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    throw new NumberFormatException();
                }
                return d;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Not a number: " + text, e);
            }
        }
    }

    private static boolean isJsonContainer(String text) {
        String trimmed = text.trim();
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
            return false;
        }
        try {
            JsonNode node = MAPPER.readTree(trimmed);
            return node != null && node.isContainerNode();
        } catch (JsonProcessingException e) {
            return false;
        }
    }
}
