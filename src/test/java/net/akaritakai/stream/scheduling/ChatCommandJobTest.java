package net.akaritakai.stream.scheduling;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Map;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.chat.ChatMessageType;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.scheduling.jobs.ChatCommandJob;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.JobDataMap;

/** The chat command a ChatCommand job's data describes. */
@Category(UnitTests.class)
public class ChatCommandJobTest {
    private static ChatSendRequest request(Map<String, String> data) {
        return ChatCommandJob.buildRequest(new JobDataMap(data));
    }

    @Test
    public void theCommandIsSentAsTextFromTheGivenNickname() {
        ChatSendRequest request = request(Map.of("nickname", "Host", "command", "/fortune"));
        assertEquals("/fortune", request.getMessage());
        assertEquals("Host", request.getNickname());
        assertEquals(ChatMessageType.TEXT, request.getMessageType());
    }

    @Test
    public void aMissingOrBlankNicknameIsTheGenie() {
        assertEquals("🧞", request(Map.of("command", "/fortune")).getNickname());
        assertEquals("🧞", request(Map.of("nickname", "  ", "command", "/fortune")).getNickname());
    }

    @Test
    public void theCommandIsRequired() {
        NullPointerException e = assertThrows(NullPointerException.class, () -> request(Map.of("nickname", "Host")));
        assertEquals("command is required", e.getMessage());
    }
}
