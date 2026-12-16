package net.akaritakai.stream.chat;

import net.akaritakai.stream.UnitTests;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.random.RandomGenerator;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class FortuneStoreTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File file(String text) throws IOException {
        File file = folder.newFile();
        Files.writeString(file.toPath(), text);
        return file;
    }

    /** How often each saying comes up when every position in the files is picked once. */
    private static Map<List<String>, Integer> everyPosition(File... files) {
        long[] next = {0};
        FortuneStore store = new FortuneStore(new RandomGenerator() {
            @Override
            public long nextLong() {
                throw new UnsupportedOperationException();
            }

            @Override
            public long nextLong(long bound) {
                assertTrue(next[0] < bound);
                return next[0];
            }
        });
        long total = 0;
        for (File file : files) {
            store.addFile(file);
            total += file.length();
        }
        Map<List<String>, Integer> counts = new TreeMap<>((a, b) -> a.toString().compareTo(b.toString()));
        for (; next[0] < total; next[0]++) {
            counts.merge(store.randomFortune(), 1, Integer::sum);
        }
        return counts;
    }

    @Test
    public void everySayingComesUpIncludingTheFirstAndLast() throws Exception {
        // Each position picks the saying it is in; a % line goes with the saying after it
        assertEquals(Map.of(List.of("one"), 4, List.of("two", "lines"), 12, List.of("é🎉"), 9),
                everyPosition(file("one\n%\ntwo\nlines\n%\né🎉\n")));
    }

    @Test
    public void everyFileIsUsed() throws Exception {
        assertEquals(Map.of(List.of("a"), 1, List.of("b"), 4, List.of("c"), 2),
                everyPosition(file("a"), file("%\nb\n"), file("c\n")));
    }

    @Test
    public void emptySayingsAreSkipped() throws Exception {
        assertEquals(List.of(List.of("a"), List.of("b")),
                List.copyOf(everyPosition(file("%\n%\n\n%\na\n%\n \n%\nb\n%\n%\n\n")).keySet()));
        assertEquals(List.of(List.of("a")),
                List.copyOf(everyPosition(file("%\n"), file("a\n"), file("%\n\n%")).keySet()));
    }

    @Test
    public void windowsLineEndsAndSpacesAroundThePercentSignAreFine() throws Exception {
        assertEquals(List.of(List.of("100%"), List.of("a", "", "b")),
                List.copyOf(everyPosition(file("a\r\n\r\nb\r\n % \r\n100%\r\n")).keySet()));
    }

    @Test
    public void thereIsNoSayingWithoutAFileThatHasOne() throws Exception {
        assertEquals(List.of(), new FortuneStore().randomFortune());
        FortuneStore store = new FortuneStore();
        store.addFile(new File(folder.getRoot(), "missing"));
        store.addFile(file(""));
        store.addFile(file("%\n\n%\n"));
        assertEquals(List.of(), store.randomFortune());
    }
}
