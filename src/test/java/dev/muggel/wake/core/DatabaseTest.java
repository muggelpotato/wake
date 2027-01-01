package dev.muggel.wake.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseTest {
    private static final String INSERT = "REPLACE INTO numbers (number) VALUES (?)";

    private final BlockingQueue<String> log = new LinkedBlockingQueue<>();
    private final List<Integer> numbers = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();
    @TempDir
    private Path folder;

    private Database open(Path file) {
        logger.setFilter(entry -> {
            log.add(entry.getMessage());
            return false;
        });
        Database database = new Database("jdbc:sqlite:" + file, Runnable::run, logger);
        database.createTable("CREATE TABLE IF NOT EXISTS numbers (number INT PRIMARY KEY)");
        database.open();
        return database;
    }

    private void readNumbers(Database database) {
        database.query("SELECT number FROM numbers", row -> row.getInt("number"), numbers::addAll);
    }

    @Test
    void savesEverythingBeforeClosing() {
        Path file = folder.resolve("test.db");
        try (Database database = open(file)) {
            for (int i = 0; i < 100; i++) {
                database.update(INSERT, i);
            }
        }
        try (Database database = open(file)) {
            readNumbers(database);
        }
        assertEquals(100, numbers.size());
        assertTrue(log.isEmpty());
    }

    @Test
    void logsOutageOnceAndRecovers() {
        try (Database database = open(folder.resolve("test.db"))) {
            database.update("nonsense");
            database.update("nonsense");
            database.update("nonsense");
            database.update(INSERT, 3);
            database.update(INSERT, 4);
            readNumbers(database);
        }
        assertEquals(List.of(3, 4), numbers);
        assertTrue(log.remove().startsWith("The database failed. Nothing is saved until it works again: [SQLITE_ERROR]"));
        assertEquals(List.of("The database works again"), List.copyOf(log));
    }

    @Test
    void failsToOpenWithoutFolder() {
        assertThrows(IllegalStateException.class, () -> open(folder.resolve("missing/test.db")).close());
    }
}