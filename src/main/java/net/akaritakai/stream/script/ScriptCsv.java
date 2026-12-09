package net.akaritakai.stream.script;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses and writes CSV for scripts, bound as {@code CSV} until csv.js replaces it with the script-facing
 * {@code CSV.parse} and {@code CSV.stringify}. Follows RFC 4180: quoted fields may hold the delimiter, doubled
 * quotes and line breaks, and lines may end with CRLF, LF or CR. csv.js checks the options; delimiter and
 * quote are single, different characters.
 */
public final class ScriptCsv {
    private static final char BOM = '﻿';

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

    /** Splits text into rows of fields; an empty line is skipped when skipEmptyLines. */
    public Parsed parse(String text, String delimiter, String quote, boolean skipEmptyLines) {
        char delim = delimiter.charAt(0);
        char q = quote.charAt(0);
        int start = !text.isEmpty() && text.charAt(0) == BOM ? 1 : 0;
        int length = text.length();
        List<String[]> rows = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quotedRow = false;
        int line = 1;
        int i = start;
        if (i == length) {
            return new Parsed(new String[0][], null);
        }
        while (true) {
            // At the start of a field.
            boolean quoted = i < length && text.charAt(i) == q;
            if (quoted) {
                quotedRow = true;
                int quoteLine = line;
                i++;
                while (true) {
                    if (i >= length) {
                        return new Parsed(null, "unterminated quoted field starting on line " + quoteLine);
                    }
                    char c = text.charAt(i);
                    if (c == q) {
                        if (i + 1 < length && text.charAt(i + 1) == q) {
                            field.append(q);
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    if (c == '\n' || (c == '\r' && (i + 1 >= length || text.charAt(i + 1) != '\n'))) {
                        line++;
                    }
                    field.append(c);
                    i++;
                }
                if (i < length) {
                    char c = text.charAt(i);
                    if (c != delim && c != '\r' && c != '\n') {
                        return new Parsed(null, "unexpected character after the closing quote on line " + line);
                    }
                }
            } else {
                while (i < length) {
                    char c = text.charAt(i);
                    if (c == delim || c == '\r' || c == '\n') {
                        break;
                    }
                    field.append(c);
                    i++;
                }
            }
            fields.add(field.toString());
            field.setLength(0);

            if (i < length && text.charAt(i) == delim) {
                i++;
                continue;
            }
            // End of a row: a line break or the end of the text.
            boolean empty = fields.size() == 1 && fields.get(0).isEmpty() && !quotedRow;
            if (!(empty && skipEmptyLines)) {
                rows.add(fields.toArray(new String[0]));
            }
            fields.clear();
            quotedRow = false;
            if (i >= length) {
                break;
            }
            if (text.charAt(i) == '\r' && i + 1 < length && text.charAt(i + 1) == '\n') {
                i++;
            }
            i++;
            line++;
            if (i >= length) {
                break; // A final line break adds no row.
            }
        }
        return new Parsed(rows.toArray(new String[0][]), null);
    }

    /** Writes rows, quoting a field only when it holds the delimiter, the quote or a line break. */
    public String format(String[][] rows, String delimiter, String quote, String newline) {
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < rows.length; r++) {
            if (r > 0) {
                out.append(newline);
            }
            String[] row = rows[r];
            for (int f = 0; f < row.length; f++) {
                if (f > 0) {
                    out.append(delimiter);
                }
                String value = row[f] == null ? "" : row[f];
                if (value.contains(delimiter) || value.contains(quote) || value.indexOf('\n') >= 0
                        || value.indexOf('\r') >= 0) {
                    out.append(quote).append(value.replace(quote, quote + quote)).append(quote);
                } else {
                    out.append(value);
                }
            }
        }
        return out.toString();
    }
}
