package net.akaritakai.stream.config;

import net.akaritakai.stream.UnitTests;
import net.sourceforge.argparse4j.ArgumentParsers;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;
import net.sourceforge.argparse4j.inf.Namespace;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class EmojiArgumentsTest {
    private static final String URL = "https://example.com/wave.png";

    private static Namespace parse(String name, String url) throws ArgumentParserException {
        ArgumentParser parser = ArgumentParsers.newFor("test").build();
        parser.addArgument("name").type(EmojiArguments::name);
        parser.addArgument("url").type(EmojiArguments::url);
        return parser.parseArgs(new String[] {name, url});
    }

    private static void assertRefused(String message, String name, String url) {
        ArgumentParserException e = assertThrows(name + " " + url, ArgumentParserException.class, () -> parse(name, url));
        assertTrue(e.getMessage(), e.getMessage().contains(message));
    }

    @Test
    public void theColonsMayBeLeftOut() throws Exception {
        for (String name : new String[] {"wave", ":wave:", ":wave", "wave:"}) {
            assertEquals(":wave:", parse(name, URL).getString("name"));
        }
        assertEquals(":+1:", parse("+1", URL).getString("name"));
        assertEquals(":wave::skin-tone-2:", parse(":wave::skin-tone-2:", URL).getString("name"));
    }

    @Test
    public void aNameIsOneWord() {
        for (String name : new String[] {"", ":", "::", ":::", "my wave", ":wave :", "wave\n"}) {
            assertRefused("one word between colons", name, URL);
        }
    }

    @Test
    public void thePictureNeedsAWebAddress() throws Exception {
        assertEquals(URL, parse("wave", URL).getString("url"));
        assertEquals("http://localhost:8080/a.gif?b=c", parse("wave", "http://localhost:8080/a.gif?b=c").getString("url"));
        // Browsers manage with a space
        assertEquals("HTTPS://example.com/my wave.png", parse("wave", "HTTPS://example.com/my wave.png").getString("url"));
        for (String url : new String[] {"", "not-a-url", "example.com/wave.png", "https://", "https:///wave.png",
                "file:///etc/passwd", "ftp://example.com/wave.png", "javascript:alert(1)"}) {
            assertRefused("full web address", "wave", url);
        }
    }
}
