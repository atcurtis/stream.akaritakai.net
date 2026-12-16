package net.akaritakai.stream.chat.command;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class FortuneTest {
    private static final UUID VIEWER = UUID.randomUUID();

    @Test
    public void everyoneSeesTheSaying() {
        reply(List.of("two", "lines"), (message, target) -> {
            assertEquals("two\nlines", message.getMessage());
            assertNull(target);
            return null;
        });
    }

    @Test
    public void onlyTheSenderIsToldThatThereAreNone() {
        reply(List.of(), (message, target) -> {
            assertEquals("There are no fortunes to tell", message.getMessage());
            assertEquals(VIEWER, target.getUuid());
            return null;
        });
    }

    private static void reply(List<String> fortune, net.akaritakai.stream.chat.ChatCommand.Response response) {
        boolean[] sent = {false};
        Fortune.reply(ChatSendRequest.builder().uuid(VIEWER).build(), fortune, (message, target) -> {
            sent[0] = true;
            return response.send(message, target);
        });
        assertTrue(sent[0]);
    }
}
