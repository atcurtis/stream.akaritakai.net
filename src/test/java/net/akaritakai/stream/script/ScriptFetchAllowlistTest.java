package net.akaritakai.stream.script;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.util.List;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.slf4j.LoggerFactory;

@Category(UnitTests.class)
public class ScriptFetchAllowlistTest {

    private static List<ScriptFetch.Site> parse(String... entries) {
        return ScriptFetch.parseAllowlist(List.of(entries), LoggerFactory.getLogger(ScriptFetchAllowlistTest.class));
    }

    private static boolean allows(List<ScriptFetch.Site> sites, String url) {
        URI uri = URI.create(url);
        String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
        return sites.stream().anyMatch(s -> s.allows(uri, path));
    }

    @Test
    public void aWildcardMatchesAnySubdomain() {
        List<ScriptFetch.Site> sites = parse("https://*.googleusercontent.com/pub/");
        assertTrue(allows(sites, "https://lh3.googleusercontent.com/pub/abc.png"));
        assertTrue(allows(sites, "https://a.b.googleusercontent.com/pub"));
        assertTrue(allows(sites, "https://LH3.GoogleUserContent.com/pub/x"));
    }

    @Test
    public void aWildcardDoesNotMatchTheBareDomainOrLookalikes() {
        List<ScriptFetch.Site> sites = parse("https://*.googleusercontent.com/pub/");
        assertFalse(allows(sites, "https://googleusercontent.com/pub/x"));
        assertFalse(allows(sites, "https://evilgoogleusercontent.com/pub/x"));
        assertFalse(allows(sites, "https://lh3.googleusercontent.com.evil.example/pub/x"));
    }

    @Test
    public void aWildcardStillNeedsTheSchemePortAndPath() {
        List<ScriptFetch.Site> sites = parse("https://*.googleusercontent.com/pub/");
        assertFalse(allows(sites, "http://lh3.googleusercontent.com/pub/x"));
        assertFalse(allows(sites, "https://lh3.googleusercontent.com:8443/pub/x"));
        assertFalse(allows(sites, "https://lh3.googleusercontent.com/private/x"));
        assertFalse(allows(sites, "https://lh3.googleusercontent.com/public/x"));
    }

    @Test
    public void aWildcardWithAPort() {
        List<ScriptFetch.Site> sites = parse("https://*.example.com:8443");
        assertTrue(allows(sites, "https://api.example.com:8443/anything"));
        assertFalse(allows(sites, "https://api.example.com/anything"));
    }

    @Test
    public void otherWildcardsAreIgnored() {
        assertEquals(List.of(), parse(
                "https://*/", "https://*.com/", "https://*", "https://foo*.example.com/",
                "https://a.*.example.com/", "https://*.*.example.com/", "*.example.com"));
    }

    @Test
    public void exactHostsStillMatchOnlyThemselves() {
        List<ScriptFetch.Site> sites = parse("https://api.example.com");
        assertTrue(allows(sites, "https://api.example.com/v1"));
        assertFalse(allows(sites, "https://x.api.example.com/v1"));
    }
}
