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
