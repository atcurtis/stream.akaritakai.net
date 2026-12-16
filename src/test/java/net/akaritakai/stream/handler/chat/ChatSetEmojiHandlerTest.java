package net.akaritakai.stream.handler.chat;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.chat.ChatEmojiEntry;
import net.akaritakai.stream.models.chat.request.ChatSetEmojisRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.net.URI;

import static org.junit.Assert.assertThrows;

/** The server refuses emoji that wouldn't work in chat, whether they come from the dashboard or the command line. */
@Category(UnitTests.class)
public class ChatSetEmojiHandlerTest {
    private static void validate(String name, String url) throws Exception {
        new ChatSetEmojiHandler(null, null, null).validateRequest(ChatSetEmojisRequest.builder().key("k")
                .emoji(ChatEmojiEntry.builder().name(name).url(url == null ? null : URI.create(url).toURL()).build())
                .build());
    }

    @Test
    public void acceptsAnEmoji() throws Exception {
        validate(":wave:", "https://example.com/wave.png");
    }

    @Test
    public void refusesWhatWouldNotWorkInChat() {
        String url = "https://example.com/wave.png";
        for (String name : new String[] {null, "wave", "::", ":my wave:"}) {
            assertThrows(name, IllegalArgumentException.class, () -> validate(name, url));
        }
        assertThrows(IllegalArgumentException.class, () -> validate(":wave:", "file:/etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> validate(":wave:", null));
    }
}
