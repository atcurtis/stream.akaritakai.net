package net.akaritakai.stream.models;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.commands.ExecuteRequest;
import net.akaritakai.stream.models.stream.request.StreamResumeRequest;
import net.akaritakai.stream.models.stream.request.StreamStartRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Requests that are logged must not put the API key in the log (#299).
 */
@Category(UnitTests.class)
public class RequestToStringTest {
    private static final String KEY = "not-a-real-key-7f3a";

    private static void assertNoKey(Object request) {
        String text = request.toString();
        assertFalse("toString leaks the key: " + text, text.contains(KEY));
    }

    @Test
    public void streamStartRequestOmitsKey() {
        StreamStartRequest request = StreamStartRequest.builder().key(KEY).name("clip.mp4").build();
        assertNoKey(request);
        assertTrue(request.toString().contains("clip.mp4"));
    }

    @Test
    public void streamResumeRequestOmitsKey() {
        assertNoKey(StreamResumeRequest.builder().key(KEY).build());
    }

    @Test
    public void executeRequestOmitsKey() {
        assertNoKey(ExecuteRequest.builder().key(KEY).build());
    }
}
