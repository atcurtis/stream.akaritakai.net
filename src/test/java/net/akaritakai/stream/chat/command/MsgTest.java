package net.akaritakai.stream.chat.command;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.ChatTarget;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class MsgTest {
    private final UUID uuid = UUID.randomUUID();
    private final List<ChatSendRequest> sent = new ArrayList<>();
    private final List<ChatTarget> targets = new ArrayList<>();

    private void run(String args) throws Exception {
        ChatSendRequest request = ChatSendRequest.builder()
                .messageType(ChatMessageType.TEXT)
                .message("/msg " + args)
                .nickname("alice")
                .source(InetAddress.getByName("192.0.2.1"))
                .uuid(uuid)
                .build();
        new Msg().execute(request, args, (r, t) -> {
            sent.add(r);
            targets.add(t);
            return null;
        });
        assertEquals(1, sent.size());
    }

    private void assertUsageErrorToSender() {
        ChatSendRequest reply = sent.get(0);
        assertEquals("🤖", reply.getNickname());
        assertEquals(Util.ANY, reply.getSource());
        assertTrue(reply.getMessage(), reply.getMessage().startsWith("Usage: /msg"));
        assertEquals(uuid, targets.get(0).getUuid());
        assertNull(targets.get(0).getNickname());
    }

    @Test
    public void nickWithoutTextIsRejected() throws Exception {
        run("bob");
        assertUsageErrorToSender();
    }

    @Test
    public void nickWithOnlyWhitespaceIsRejected() throws Exception {
        run("bob   ");
        assertUsageErrorToSender();
    }

    @Test
    public void blankArgsAreRejected() throws Exception {
        run("");
        assertUsageErrorToSender();
    }

    @Test
    public void whitespaceArgsAreRejected() throws Exception {
        run("   ");
        assertUsageErrorToSender();
    }

    @Test
    public void messageIsSentToNickAndSender() throws Exception {
        run("bob hello there");
        ChatSendRequest msg = sent.get(0);
        assertEquals("hello there", msg.getMessage());
        assertEquals("alice➔bob", msg.getNickname());
        assertEquals(InetAddress.getByName("192.0.2.1"), msg.getSource());
        assertEquals(Set.of("bob", "alice"), targets.get(0).getNickname());
    }
}
