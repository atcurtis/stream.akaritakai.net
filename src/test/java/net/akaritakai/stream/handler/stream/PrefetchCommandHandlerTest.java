package net.akaritakai.stream.handler.stream;

import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.stream.request.StreamPrefetchRequest;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.time.Duration;

import static org.junit.Assert.assertThrows;

@Category(UnitTests.class)
public class PrefetchCommandHandlerTest {
    private final PrefetchCommandHandler handler = new PrefetchCommandHandler(request -> true, null);

    private static StreamPrefetchRequest.StreamPrefetchRequestBuilder valid() {
        return StreamPrefetchRequest.builder().key("k").name("clip");
    }

    @Test
    public void acceptsANameWithOrWithoutASeekTime() {
        handler.validateRequest(valid().build());
        handler.validateRequest(valid().seekTime(Duration.ofSeconds(25)).build());
    }

    @Test
    public void rejectsAMissingName() {
        assertThrows(RuntimeException.class, () -> handler.validateRequest(valid().name(null).build()));
    }

    @Test
    public void rejectsANegativeSeekTime() {
        assertThrows(IllegalArgumentException.class,
                () -> handler.validateRequest(valid().seekTime(Duration.ofSeconds(-1)).build()));
    }
}
