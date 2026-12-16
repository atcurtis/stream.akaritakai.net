package net.akaritakai.stream.chat.command;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.handler.Util;
import net.akaritakai.stream.chat.ChatCommand;
import net.akaritakai.stream.models.chat.ChatMessage;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.ChatTarget;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class MsgTest {
    private UUID uuid = UUID.randomUUID();
    private String clientId = "alice-tab";
    private final Map<String, String> holders = Map.of("bob", "bob-tab");
    private final List<ChatSendRequest> sent = new ArrayList<>();
    private final List<ChatTarget> targets = new ArrayList<>();

    private void run(String args) throws Exception {
        ChatSendRequest request = ChatSendRequest.builder()
                .messageType(ChatMessageType.TEXT)
                .message("/msg " + args)
                .nickname("alice")
                .source(InetAddress.getByName("192.0.2.1"))
                .clientId(clientId)
                .uuid(uuid)
                .build();
        new Msg().execute(request, args, new ChatCommand.Response() {
            @Override
            public ChatMessage send(ChatSendRequest r, ChatTarget t) {
                sent.add(r);
                targets.add(t);
                return null;
            }

            @Override
            public String holder(String nick) {
                return holders.get(nick);
            }
        });
        assertEquals(1, sent.size());
    }

    private void assertUsageErrorToSender() {
        ChatSendRequest reply = sent.get(0);
        assertEquals("🤖", reply.getNickname());
        assertEquals(Util.ANY, reply.getSource());
        assertTrue(reply.getMessage(), reply.getMessage().startsWith("Usage: /msg"));
        assertEquals(uuid, targets.get(0).getUuid());
        assertNull(targets.get(0).getClients());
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
        assertEquals(Set.of("bob-tab", "alice-tab"), targets.get(0).getClients());
    }

    @Test
    public void aNickNobodyHasIsReportedToTheSenderOnly() throws Exception {
        run("nobody hello there");
        assertEquals("Nobody is using the nick nobody", sent.get(0).getMessage());
        assertEquals(uuid, targets.get(0).getUuid());
    }

    @Test
    public void anEmoteTypedAsANickIsNotShownInTheReply() throws Exception {
        run(":emote: hello there");
        assertEquals("Nobody is using the nick emote", sent.get(0).getMessage());
    }

    @Test
    public void aMessageFromTheApiOrAJobGoesToTheRecipientOnly() throws Exception {
        uuid = null;
        clientId = null;
        run("bob hello there");
        assertEquals(Set.of("bob-tab"), targets.get(0).getClients());
    }

    @Test
    public void anErrorForTheApiOrAJobIsShownToNobody() throws Exception {
        uuid = null;
        clientId = null;
        run("nobody hello there");
        assertEquals(Set.of(), targets.get(0).getClients());
    }
}
