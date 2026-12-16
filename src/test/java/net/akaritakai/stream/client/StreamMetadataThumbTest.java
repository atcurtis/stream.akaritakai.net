package net.akaritakai.stream.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.stream.StreamMetadata;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** The optional thumb field of a media item's metadata. */
@Category(UnitTests.class)
public class StreamMetadataThumbTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    public void metadataWithAThumbIsRead() throws Exception {
        StreamMetadata metadata = MAPPER.readValue(
                "{\"name\":\"Kuma EP 7\",\"playlist\":\"p.m3u8\",\"duration\":1000,\"thumb\":\"kuma7.jpg\"}",
                StreamMetadata.class);
        assertEquals("kuma7.jpg", metadata.getThumb());
    }

    @Test
    public void metadataWithoutAThumbStillReadsAndWritesNoThumb() throws Exception {
        StreamMetadata metadata = MAPPER.readValue("{\"name\":\"Kuma EP 7\",\"playlist\":\"p.m3u8\"}",
                StreamMetadata.class);
        assertNull(metadata.getThumb());
        assertFalse(MAPPER.writeValueAsString(metadata), MAPPER.writeValueAsString(metadata).contains("thumb"));
    }

    @Test
    public void theStreamListKeepsTheThumb() {
        StreamMetadata metadata = StreamMetadata.builder().name("Kuma EP 7").playlist("p.m3u8").thumb("kuma7.jpg")
                .build();
        assertEquals("kuma7.jpg", AwsS3Client.makeStreamEntry("kuma7", metadata).getMetadata().getThumb());
    }
}
