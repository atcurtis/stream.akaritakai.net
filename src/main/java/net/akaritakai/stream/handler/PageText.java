package net.akaritakai.stream.handler;

import org.apache.commons.text.StringEscapeUtils;
import org.apache.commons.text.StringSubstitutor;
import org.apache.commons.text.lookup.StringLookupFactory;

import java.util.Map;

/**
 * Fills the web pages' placeholders, such as {@code ${viewerTitle:-Stream}}, from the config's {@code pageText}.
 * The text after {@code :-} is the page's own default. Only pageText's values are available: no environment,
 * system property, file or other lookups. Values are escaped for HTML, and a placeholder that is neither
 * configured nor given a default is left as written.
 */
public final class PageText {
    private final StringSubstitutor _substitutor;

    public PageText(Map<String, String> values) {
        Map<String, String> text = values == null ? Map.of() : Map.copyOf(values);
        _substitutor = new StringSubstitutor(StringLookupFactory.INSTANCE.functionStringLookup(name -> {
            String value = text.get(name);
            return value == null ? null : StringEscapeUtils.escapeXml10(value);
        }))
                .setEnableSubstitutionInVariables(false)
                .setDisableSubstitutionInValues(true);
    }

    public String fill(String html) {
        return _substitutor.replace(html);
    }
}
