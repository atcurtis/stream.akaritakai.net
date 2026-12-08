package net.akaritakai.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Copies the SQLite database to {@code <name>.<yyyyMMddHHmmss>.bak} before the server opens it.
 * Once the server has started, the backup is deleted if the schema didn't change, and kept if it did
 * (a migration ran) or if startup never completed. SQLite's journal files, if present, are copied the
 * same way so the backup can be restored as a set.
 */
public final class DatabaseBackup {
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseBackup.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String[] SIDECARS = {"-journal", "-wal", "-shm"};

    private final Path database;
    private final List<Path> copies;
    private final List<String> schema;

    private DatabaseBackup(Path database, List<Path> copies, List<String> schema) {
        this.database = database;
        this.copies = copies;
        this.schema = schema;
    }

    /** Backs up {@code database} if it exists. Call before anything opens it. */
    public static DatabaseBackup create(Path database, Clock clock) throws IOException, SQLException {
        if (!Files.exists(database)) {
            LOG.info("No database at {} yet; nothing to back up", database);
            return new DatabaseBackup(database, List.of(), null);
        }
        String stamp = LocalDateTime.now(clock).format(STAMP);
        List<Path> copies = new ArrayList<>();
        for (int attempt = 0; copies.isEmpty(); attempt++) {
            String suffix = "." + stamp + (attempt == 0 ? "" : "-" + attempt) + ".bak";
            try {
                copies.add(copy(database, suffix));
            } catch (FileAlreadyExistsException e) {
                continue; // a backup from the same second; never overwrite it
            }
            for (String sidecar : SIDECARS) {
                Path file = database.resolveSibling(database.getFileName() + sidecar);
                if (Files.exists(file)) {
                    copies.add(copy(file, suffix));
                }
            }
        }
        LOG.info("Backed up {} to {}", database, copies.get(0));
        return new DatabaseBackup(database, copies, readSchema(database));
    }

    private static Path copy(Path file, String suffix) throws IOException {
        Path target = file.resolveSibling(file.getFileName() + suffix);
        return Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
    }

    /**
     * Call once the server has started. Deletes the backup if the schema is unchanged.
     *
     * @return whether a backup was kept
     */
    public boolean startupSucceeded() throws IOException, SQLException {
        if (copies.isEmpty()) {
            return false;
        }
        if (!schema.equals(readSchema(database))) {
            LOG.info("Database schema changed during startup; keeping backup {}", copies.get(0));
            return true;
        }
        for (Path copy : copies) {
            Files.deleteIfExists(copy);
        }
        LOG.info("Database schema unchanged; deleted backup {}", copies.get(0));
        return false;
    }

    private static List<String> readSchema(Path database) throws SQLException {
        List<String> schema = new ArrayList<>();
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT type, name, tbl_name, sql FROM sqlite_master ORDER BY type, name")) {
            while (rs.next()) {
                schema.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3) + "|" + rs.getString(4));
            }
        }
        return schema;
    }
}
