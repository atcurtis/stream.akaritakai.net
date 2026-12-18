package net.akaritakai.stream.handler;

import static org.junit.Assert.assertEquals;

import java.util.Map;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** The config's pageText fills placeholders in the web pages, and nothing else can. */
@Category(UnitTests.class)
public class PageTextTest {
    private static String fill(String html, Map<String, String> values) {
        return new PageText(values).fill(html);
    }

    @Test
    public void aConfiguredValueReplacesItsPlaceholder() {
        assertEquals("<title>Movie Night</title>",
                fill("<title>${viewerTitle:-Stream}</title>", Map.of("viewerTitle", "Movie Night")));
    }

    @Test
    public void thePagesDefaultIsUsedWhenNothingIsConfigured() {
        assertEquals("<title>Stream</title>", fill("<title>${viewerTitle:-Stream}</title>", Map.of()));
        assertEquals("<title>Stream</title>", fill("<title>${viewerTitle:-Stream}</title>", null));
    }

    @Test
    public void valuesAreHtmlEscaped() {
        assertEquals("<title>&lt;b&gt;Tom &amp; Jerry&quot;</title>",
                fill("<title>${viewerTitle}</title>", Map.of("viewerTitle", "<b>Tom & Jerry\"")));
    }

    @Test
    public void anUnknownPlaceholderWithoutADefaultIsLeftAsWritten() {
        assertEquals("<p>${nothing}</p>", fill("<p>${nothing}</p>", Map.of("viewerTitle", "x")));
    }

    @Test
    public void noOtherLookupsAreAvailable() {
        String html = "${env:HOME} ${sys:user.home} ${file:UTF-8:/etc/hostname} ${script:js:1+1}";
        assertEquals(html, fill(html, Map.of()));
    }

    @Test
    public void aValueIsNotFilledInAgain() {
        assertEquals("<p>${b}</p>", fill("<p>${a}</p>", Map.of("a", "${b}", "b", "x")));
    }

    @Test
    public void nonAsciiTextIsKept() {
        assertEquals("<title>Café 🎬</title>", fill("<title>${t}</title>", Map.of("t", "Café 🎬")));
    }
}
