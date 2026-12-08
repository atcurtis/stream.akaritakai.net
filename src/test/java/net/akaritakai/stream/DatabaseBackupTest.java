package net.akaritakai.stream;

import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class DatabaseBackupTest {
    // 2026-12-08 04:15:09 in Los Angeles.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T12:15:09Z"), ZoneId.of("America/Los_Angeles"));

    private Path dir;
    private Path db;

    @Before
    public void setUp() throws Exception {
        dir = Files.createTempDirectory("db-backup-");
        db = dir.resolve("data.db");
        sql("CREATE TABLE STATE (NAME TEXT PRIMARY KEY, VALUE TEXT)", "INSERT INTO STATE VALUES ('a', '1')");
    }

    private void sql(String... statements) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement stmt = conn.createStatement()) {
            for (String s : statements) {
                stmt.executeUpdate(s);
            }
        }
    }

    private Path backup() {
        return dir.resolve("data.db.20261208041509.bak");
    }

    @Test
    public void copiesTheDatabaseToATimestampedBackup() throws Exception {
        DatabaseBackup.create(db, CLOCK);
        assertTrue(Files.exists(backup()));
        assertArrayEquals(Files.readAllBytes(db), Files.readAllBytes(backup()));
    }

    @Test
    public void deletesTheBackupWhenStartupSucceedsWithoutSchemaChanges() throws Exception {
        DatabaseBackup backup = DatabaseBackup.create(db, CLOCK);
        sql("INSERT INTO STATE VALUES ('b', '2')"); // data changes don't count
        assertFalse(backup.startupSucceeded());
        assertFalse(Files.exists(backup()));
    }

    @Test
    public void keepsTheBackupWhenTheSchemaChanged() throws Exception {
        DatabaseBackup backup = DatabaseBackup.create(db, CLOCK);
        sql("ALTER TABLE STATE ADD COLUMN NOTE TEXT");
        assertTrue(backup.startupSucceeded());
        assertTrue(Files.exists(backup()));
    }

    @Test
    public void keepsTheBackupUntilStartupSucceeds() throws Exception {
        DatabaseBackup.create(db, CLOCK); // startup never reports success, e.g. it failed
        assertTrue(Files.exists(backup()));
    }

    @Test
    public void doesNotOverwriteAnEarlierBackupFromTheSameSecond() throws Exception {
        DatabaseBackup.create(db, CLOCK);
        byte[] first = Files.readAllBytes(backup());
        sql("INSERT INTO STATE VALUES ('c', '3')");
        DatabaseBackup.create(db, CLOCK);
        assertArrayEquals(first, Files.readAllBytes(backup()));
        assertTrue(Files.exists(dir.resolve("data.db.20261208041509-1.bak")));
    }

    @Test
    public void makesNoBackupForANewDatabase() throws Exception {
        Path fresh = dir.resolve("new.db");
        DatabaseBackup backup = DatabaseBackup.create(fresh, CLOCK);
        assertFalse(backup.startupSucceeded());
        try (var files = Files.list(dir)) {
            assertEquals(0, files.filter(f -> f.getFileName().toString().startsWith("new.db")).count());
        }
    }
}
