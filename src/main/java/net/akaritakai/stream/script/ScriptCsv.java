package net.akaritakai.stream.script;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.QuoteMode;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and writes CSV for scripts with Apache Commons CSV, bound as {@code CSV} until csv.js replaces it
 * with the script-facing {@code CSV.parse} and {@code CSV.stringify}. Follows RFC 4180: quoted fields may
 * hold the delimiter, doubled quotes and line breaks, and lines may end with CRLF, LF or CR. csv.js checks
 * the options; delimiter and quote are single, different characters.
 */
public final class ScriptCsv {
    private static final char BOM = '﻿';
    /** Commons CSV's message for a quoted field that never ends. */
    private static final Pattern UNTERMINATED = Pattern.compile(
            "\\(startline (\\d+)\\) EOF reached before encapsulated token finished");
    /** Commons CSV's message for text after a closing quote. */
    private static final Pattern AFTER_QUOTE = Pattern.compile(
            "Invalid character between encapsulated token and delimiter at line: (\\d+)");

    /** Parsed rows, or why the text couldn't be parsed. */
    public static final class Parsed {
        private final String[][] rows;
        private final String error;

        private Parsed(String[][] rows, String error) {
            this.rows = rows;
            this.error = error;
        }

        public String[][] rows() {
            return rows;
        }

        public String error() {
            return error;
        }
    }

    private static CSVFormat format(String delimiter, String quote) {
        return CSVFormat.RFC4180.builder()
                .setDelimiter(delimiter.charAt(0))
                .setQuote(quote.charAt(0))
                .get();
    }

    /** Splits text into rows of fields; an empty line is skipped when skipEmptyLines. */
    public Parsed parse(String text, String delimiter, String quote, boolean skipEmptyLines) {
        // Commons CSV keeps a byte order mark as part of the first field.
        String csv = !text.isEmpty() && text.charAt(0) == BOM ? text.substring(1) : text;
        CSVFormat format = format(delimiter, quote).builder().setIgnoreEmptyLines(skipEmptyLines).get();
        List<String[]> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(new StringReader(csv), format)) {
            for (CSVRecord record : parser) {
                rows.add(record.values());
            }
        } catch (IOException | UncheckedIOException | IllegalStateException e) {
            return new Parsed(null, explain(e));
        }
        return new Parsed(rows.toArray(new String[0][]), null);
    }

    /** Commons CSV's message, reworded where it is unclear to script authors. */
    private static String explain(Exception e) {
        Throwable cause = e instanceof UncheckedIOException && e.getCause() != null ? e.getCause() : e;
        String message = String.valueOf(cause.getMessage());
        Matcher m = UNTERMINATED.matcher(message);
        if (m.find()) {
            return "unterminated quoted field starting on line " + m.group(1);
        }
        m = AFTER_QUOTE.matcher(message);
        return m.find() ? "unexpected character after the closing quote on line " + m.group(1) : message;
    }

    /**
     * Writes rows, quoting a field when it holds the delimiter, the quote or a line break, and in the few
     * other cases Commons CSV quotes to be safe, such as a field starting with a space.
     */
    public String format(String[][] rows, String delimiter, String quote, String newline) {
        CSVFormat format = format(delimiter, quote).builder()
                .setQuoteMode(QuoteMode.MINIMAL)
                .setRecordSeparator(newline)
                .get();
        StringBuilder out = new StringBuilder();
        try (CSVPrinter printer = new CSVPrinter(out, format)) {
            for (String[] row : rows) {
                printer.printRecord((Object[]) row);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e); // A StringBuilder doesn't throw.
        }
        // Like JSON.stringify, no line break after the last row.
        int end = out.length();
        if (rows.length > 0 && end >= newline.length() && out.substring(end - newline.length()).equals(newline)) {
            out.setLength(end - newline.length());
        }
        return out.toString();
    }
}
