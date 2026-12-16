package net.akaritakai.stream.client;

import com.amazonaws.SdkClientException;
import com.amazonaws.services.s3.AbstractAmazonS3;
import com.amazonaws.services.s3.model.ObjectListing;
import com.amazonaws.services.s3.model.S3Object;
import com.amazonaws.services.s3.model.S3ObjectSummary;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.models.stream.StreamEntry;
import net.akaritakai.stream.models.stream.StreamMetadata;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.Assert.*;

/** Listing the media, when some of it has metadata that can't be read. */
@Category(UnitTests.class)
public class ListMetadataNamesTest {
    private static final String GOOD = "{\"name\":\"Holiday Film\",\"playlist\":\"p.m3u8\",\"duration\":1000}";
    /** By media name; they sort on both sides of the good ones. */
    private static final Map<String, String> BAD = Map.of(
            "a-unknown-field", "{\"name\":\"Bad\",\"playlist\":\"p.m3u8\",\"year\":1999}",
            "b-missing-comma", "{\"name\":\"Bad\" \"playlist\":\"p.m3u8\"}",
            "y-empty", "",
            "z-null", "null");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Vertx vertx;

    @Before
    public void startVertx() {
        vertx = Vertx.vertx();
    }

    @After
    public void closeVertx() throws Exception {
        get(vertx.close());
    }

    private static <T> T get(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static List<String> names(AwsS3Client client, Predicate<String> matcher) throws Exception {
        return get(client.listMetadataNames(matcher)).stream().map(StreamEntry::getName).sorted().toList();
    }

    private static Map<String, String> media(Map<String, String> bad) {
        Map<String, String> media = new TreeMap<>(bad);
        media.put("film-1", GOOD);
        media.put("film-2", GOOD);
        return media;
    }

    private FakeAwsS3Client local(Map<String, String> media) throws Exception {
        for (Map.Entry<String, String> item : media.entrySet()) {
            Path directory = Files.createDirectory(folder.getRoot().toPath().resolve(item.getKey()));
            Files.writeString(directory.resolve("metadata.json"), item.getValue());
        }
        return new FakeAwsS3Client(vertx,
                ConfigData.builder().mediaRootDir(folder.getRoot().getPath()).development(true).build());
    }

    private AwsS3Client s3(Map<String, String> media) {
        return new AwsS3Client(vertx, new Bucket(media), "bucket");
    }

    @Test
    public void aFolderLeavesOutBadMetadata() throws Exception {
        assertEquals(List.of("film-1", "film-2"), names(local(media(BAD)), any -> true));
    }

    @Test
    public void aFolderLeavesOutMetadataItCannotOpen() throws Exception {
        FakeAwsS3Client client = local(media(Map.of()));
        Files.createDirectories(folder.getRoot().toPath().resolve("a-directory/metadata.json"));
        assertEquals(List.of("film-1", "film-2"), names(client, any -> true));
    }

    @Test
    public void aBucketLeavesOutBadMetadata() throws Exception {
        assertEquals(List.of("film-1", "film-2"), names(s3(media(BAD)), any -> true));
    }

    @Test
    public void aFilterWorksWhenMetadataHasNoName() throws Exception {
        Map<String, String> media = media(Map.of("a-nameless", "{\"playlist\":\"p.m3u8\",\"live\":true}"));
        Predicate<String> holiday = name -> name.contains("Holiday");
        assertEquals(List.of("film-1", "film-2"), names(local(media), holiday));
        assertEquals(List.of("film-1", "film-2"), names(s3(media), holiday));
    }

    @Test
    public void aFilmWithNoNameTakesItsStreamName() throws Exception {
        Map<String, String> media = Map.of(
                "friday-live", "{\"playlist\":\"p.m3u8\",\"live\":true,\"thumb\":\"t.jpg\"}",
                "friday-blank", "{\"name\":\" \",\"playlist\":\"p.m3u8\"}");
        for (AwsS3Client client : List.of(local(media), s3(media))) {
            StreamMetadata live = get(client.getMetadata("friday-live"));
            assertEquals("friday-live", live.getName());
            assertEquals("p.m3u8", live.getPlaylist());
            assertEquals("t.jpg", live.getThumb());
            assertTrue(live.isLive());
            assertEquals("friday-blank", get(client.getMetadata("friday-blank")).getName());
            for (StreamEntry entry : get(client.listMetadataNames(any -> true))) {
                assertEquals(entry.getName(), entry.getMetadata().getName());
            }
        }
    }

    @Test
    public void aBucketThatCannotBeReadStillFails() {
        AwsS3Client client = new AwsS3Client(vertx, new Bucket(media(Map.of())) {
            @Override
            public S3Object getObject(String bucketName, String key) {
                throw new SdkClientException("no connection");
            }
        }, "bucket");
        ExecutionException e = assertThrows(ExecutionException.class, () -> names(client, any -> true));
        assertEquals("no connection", e.getCause().getMessage());
    }

    private static class Bucket extends AbstractAmazonS3 {
        private final Map<String, String> media;

        Bucket(Map<String, String> media) {
            this.media = media;
        }

        @Override
        public ObjectListing listObjects(String bucketName, String prefix) {
            ObjectListing listing = new ObjectListing();
            for (String name : media.keySet()) {
                S3ObjectSummary summary = new S3ObjectSummary();
                summary.setKey(prefix + name + "/metadata.json");
                listing.getObjectSummaries().add(summary);
            }
            return listing;
        }

        @Override
        public S3Object getObject(String bucketName, String key) {
            S3Object object = new S3Object();
            object.setObjectContent(new ByteArrayInputStream(
                    media.get(key.split("/")[1]).getBytes(StandardCharsets.UTF_8)));
            return object;
        }
    }
}
