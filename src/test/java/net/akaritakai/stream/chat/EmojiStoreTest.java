package net.akaritakai.stream.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.scheduling.TestDatabase;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** Custom emojis in the store: added, found, removed. The tests share one database, so names are unique. */
@Category(UnitTests.class)
public class EmojiStoreTest {
    private EmojiStore store;
    private String name;

    @Before
    public void setUp() throws Exception {
        TestDatabase.scheduler(); // creates the shared database, EMOJIS table included
        store = new EmojiStore();
        name = ":t" + UUID.randomUUID().toString().substring(0, 8) + ":";
    }

    @Test
    public void aRemovedEmojiIsGone() {
        store.setCustomEmoji(name, "https://example.com/a.png");
        assertNotNull(store.findCustomEmoji(name));

        assertTrue(store.removeCustomEmoji(name));
        assertNull(store.findCustomEmoji(name));
        assertNull("not in the database either", new EmojiStore().findCustomEmoji(name));
        assertEquals(0, store.listEmojis(name, 10).size());
    }

    @Test
    public void anEmojiCanBeAddedAgainAfterItIsRemoved() {
        store.setCustomEmoji(name, "https://example.com/a.png");
        store.removeCustomEmoji(name);
        assertNull(store.findCustomEmoji(name));

        store.setCustomEmoji(name, "https://example.com/b.png");
        assertEquals("https://example.com/b.png", store.findCustomEmoji(name).url);
    }

    /** A unique name made of id and the given parts, e.g. id("_", "thumbs", "up") is ":t1234abcd_thumbs_up:". */
    private String id(String separator, String... parts) {
        return ":" + name.substring(1, name.length() - 1) + separator + String.join(separator, parts) + ":";
    }

    /** Looks up with a fresh store, so the lookup goes to the database rather than another store's cache. */
    private static Emoji lookUp(String typed) {
        return new EmojiStore().findCustomEmoji(typed);
    }

    @Test
    public void underscoresMayHaveBeenHyphens() {
        store.setCustomEmoji(id("-", "thumbs", "up"), "https://example.com/up.png");
        Emoji found = lookUp(id("_", "thumbs", "up"));
        assertEquals("https://example.com/up.png", found.url);
        assertEquals("under the name typed, so chat shows it there", id("_", "thumbs", "up"), found.name);
    }

    @Test
    public void hyphensMayHaveBeenUnderscores() {
        store.setCustomEmoji(id("_", "thumbs", "up"), "https://example.com/up.png");
        assertEquals("https://example.com/up.png", lookUp(id("-", "thumbs", "up")).url);
    }

    @Test
    public void underscoresAndHyphensMayBeSwapped() {
        String stored = name.substring(0, name.length() - 1) + "_big-cat:";
        String typed = name.substring(0, name.length() - 1) + "-big_cat:";
        store.setCustomEmoji(stored, "https://example.com/cat.png");
        assertEquals("https://example.com/cat.png", lookUp(typed).url);
    }

    @Test
    public void separatorsMayBeLeftOut() {
        store.setCustomEmoji(id("", "thumbs", "up"), "https://example.com/up.png");
        Emoji found = lookUp(name.substring(0, name.length() - 1) + "_thumbs-up:");
        assertEquals("https://example.com/up.png", found.url);
    }

    @Test
    public void anExactMatchWins() {
        store.setCustomEmoji(id("_", "x"), "https://example.com/under.png");
        store.setCustomEmoji(id("-", "x"), "https://example.com/hyphen.png");
        assertEquals("https://example.com/under.png", lookUp(id("_", "x")).url);
        assertEquals("https://example.com/hyphen.png", lookUp(id("-", "x")).url);
    }

    @Test
    public void aVariantOfAMisrememberedEmojiFindsItsBase() {
        store.setCustomEmoji(id("-", "big", "wave"), "https://example.com/wave.png");
        Emoji found = lookUp(id("_", "big", "wave").replaceAll(":$", "::skin-tone-2:"));
        assertEquals("https://example.com/wave.png", found.url);
        assertEquals(id("_", "big", "wave"), found.name);
    }

    @Test
    public void aMissingEmojiIsStillMissing() {
        assertNull(lookUp(id("_", "no", "such")));
        assertNull(lookUp(name));
    }

    @Test
    public void removingAnUnknownEmojiChangesNothing() {
        assertFalse(store.removeCustomEmoji(name));
    }

    @Test
    public void aBlankUrlIsRejectedForWhatItIs() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> store.setCustomEmoji(name, "  "));
        assertEquals("emoji URL cannot be blank", e.getMessage());
    }

    @Test
    public void aNameWithoutColonsIsRejectedForWhatItIs() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> store.setCustomEmoji("plain", "https://example.com/a.png"));
        assertEquals("emoji starts and ends with a colon", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> store.removeCustomEmoji("plain"));
    }
}
