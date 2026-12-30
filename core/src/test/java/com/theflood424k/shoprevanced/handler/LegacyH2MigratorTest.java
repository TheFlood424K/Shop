package com.theflood424k.shoprevanced.handler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyH2MigratorTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void migratesLegacyRowsAndPreservesOriginalBackup() throws Exception {
        Path database = temporaryDirectory.resolve("shop_history");
        Path databaseFile = databaseFile(database);
        createLegacyDatabase(database);
        byte[] originalBytes = Files.readAllBytes(databaseFile);

        Optional<Path> backup = migrator().migrateIfNecessary(database, "sa", "");

        assertTrue(backup.isPresent());
        assertArrayEquals(originalBytes, Files.readAllBytes(backup.get()));
        try (Connection connection = openCurrent(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT player, amount FROM shop_transaction WHERE id = 1")) {
            assertTrue(rows.next());
            assertEquals("legacy-player", rows.getString("player"));
            assertEquals(12, rows.getInt("amount"));
            assertFalse(rows.next());
        }
        assertEquals(0, temporaryArtifacts().count(), "successful migration should remove temporary files");
        assertTrue(migrator().migrateIfNecessary(database, "sa", "").isEmpty(),
                "a current H2 database must not be migrated again");
        assertEquals(1, backups().count(), "an idempotent retry must not create another backup");
    }

    @Test
    void corruptDatabaseIsNotReplacedOrBackedUp() throws Exception {
        Path database = temporaryDirectory.resolve("corrupt_history");
        Path databaseFile = databaseFile(database);
        Files.createDirectories(databaseFile.getParent());
        byte[] invalidHeader = "not an H2 database".getBytes(StandardCharsets.UTF_8);
        Files.write(databaseFile, invalidHeader);

        assertThrows(SQLException.class, () -> migrator().migrateIfNecessary(database, "sa", ""));

        assertArrayEquals(invalidHeader, Files.readAllBytes(databaseFile));
        assertEquals(0, backups().count());
        assertEquals(0, temporaryArtifacts().count());
    }

    @Test
    void failedExportRestoresExactOriginalAndPreservesSafetyBackup() throws Exception {
        Path database = temporaryDirectory.resolve("failed_export_history");
        Path databaseFile = databaseFile(database);
        createLegacyDatabase(database);
        byte[] originalBytes = Files.readAllBytes(databaseFile);

        assertThrows(SQLException.class,
                () -> migrator().migrateIfNecessary(database, "sa", "wrong-password"));

        List<Path> backups = backups().toList();
        assertEquals(1, backups.size());
        assertArrayEquals(originalBytes, Files.readAllBytes(backups.getFirst()));
        assertArrayEquals(originalBytes, Files.readAllBytes(databaseFile));
        assertEquals(0, temporaryArtifacts().count(), "a rolled-back migration should remove temporary files");
        assertNoIsolatedH2DriverRegistered();
    }

    @Test
    void incompleteSnapshotIsNeverTrustedOverPublishedBackup() throws Exception {
        Path database = temporaryDirectory.resolve("incomplete_snapshot_history");
        Path databaseFile = databaseFile(database);
        createLegacyDatabase(database);
        byte[] originalBytes = Files.readAllBytes(databaseFile);
        Path backup = database.resolveSibling(databaseFile.getFileName() + ".pre-h2-migration-test");
        Path temporary = Files.createTempDirectory(temporaryDirectory,
                databaseFile.getFileName() + ".h2-migration-");
        Path marker = database.resolveSibling(databaseFile.getFileName() + ".h2-migration-in-progress");
        Files.copy(databaseFile, backup);
        Files.write(databaseFile, "partial-live-file".getBytes(StandardCharsets.UTF_8));
        Files.write(temporary.resolve("original.snapshot.partial"),
                "incomplete-snapshot".getBytes(StandardCharsets.UTF_8));
        Files.write(marker, List.of(backup.toString(), temporary.toString()), StandardCharsets.UTF_8);

        Optional<Path> migratedBackup = migrator().migrateIfNecessary(database, "sa", "");

        assertTrue(migratedBackup.isPresent());
        assertArrayEquals(originalBytes, Files.readAllBytes(backup));
        assertFalse(Files.exists(temporary));
        assertEquals(0, temporaryArtifacts().count());
        try (Connection connection = openCurrent(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT amount FROM shop_transaction WHERE id = 1")) {
            assertTrue(rows.next());
            assertEquals(12, rows.getInt("amount"));
        }
    }

    @Test
    void interruptedMigrationRestoresOriginalBeforeRetry() throws Exception {
        Path database = temporaryDirectory.resolve("interrupted_history");
        Path databaseFile = databaseFile(database);
        createLegacyDatabase(database);
        Path backup = database.resolveSibling(databaseFile.getFileName() + ".pre-h2-migration-test");
        Path temporary = Files.createTempDirectory(temporaryDirectory,
                databaseFile.getFileName() + ".h2-migration-");
        Path marker = database.resolveSibling(databaseFile.getFileName() + ".h2-migration-in-progress");
        Files.move(databaseFile, backup);
        Files.write(databaseFile, "partial-live-file".getBytes(StandardCharsets.UTF_8));
        Files.write(temporary.resolve("recovered.mv.db"), "partial-staging-file".getBytes(StandardCharsets.UTF_8));
        Files.write(marker, List.of(backup.toString(), temporary.toString()), StandardCharsets.UTF_8);

        Optional<Path> migratedBackup = migrator().migrateIfNecessary(database, "sa", "");

        assertTrue(migratedBackup.isPresent());
        assertTrue(Files.exists(databaseFile));
        try (Connection connection = openCurrent(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT amount FROM shop_transaction WHERE id = 1")) {
            assertTrue(rows.next());
            assertEquals(12, rows.getInt("amount"));
        }
        assertFalse(Files.exists(temporary));
        assertEquals(0, temporaryArtifacts().count());
    }

    @Test
    void formatTwoDatabaseOpensDirectlyWithoutMigrationAndPreservesData() throws Exception {
        Path database = temporaryDirectory.resolve("format_two_history");
        Path databaseFile = databaseFile(database);
        createFormatTwoDatabase(database);
        byte[] originalBytes = Files.readAllBytes(databaseFile);

        Optional<Path> backup = migrator().migrateIfNecessary(database, "sa", "");

        // Format-2 databases are readable by the bundled H2 2.5.252 driver directly;
        // no migration, no backup, and the original file must be untouched.
        assertFalse(backup.isPresent(), "format-2 database should not require migration");
        assertArrayEquals(originalBytes, Files.readAllBytes(databaseFile),
                "original format-2 file must not be modified");
        assertEquals(0, temporaryArtifacts().count(),
                "no temporary migration files should remain for a format-2 database");
        try (Connection connection = openCurrent(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT player, amount FROM shop_transaction WHERE id = 1")) {
            assertTrue(rows.next());
            assertEquals("format-two-player", rows.getString("player"));
            assertEquals(42, rows.getInt("amount"));
            assertFalse(rows.next());
        }
        assertTrue(migrator().migrateIfNecessary(database, "sa", "").isEmpty(),
                "an already-openable format-2 database must not be migrated again");
        assertEquals(0, backups().count(), "a retry must not create a backup");
    }

    private void createFormatTwoDatabase(Path database) throws Exception {
        Properties credentials = new Properties();
        credentials.setProperty("user", "sa");
        credentials.setProperty("password", "");
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:" + database.toAbsolutePath() + ";MODE=MySQL", credentials);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE shop_transaction "
                    + "(id INT AUTO_INCREMENT PRIMARY KEY, player VARCHAR(64), amount INT)");
            statement.execute("INSERT INTO shop_transaction(player, amount) VALUES('format-two-player', 42)");
        }
    }

    @Test
    void formatTwoDatabaseFromV21214MigratesAndPreservesRows() throws Exception {
        Path database = temporaryDirectory.resolve("format_two_v21214_history");
        Path databaseFile = databaseFile(database);
        createFormatTwoDatabaseWithV21214(database);
        byte[] originalBytes = Files.readAllBytes(databaseFile);

        Optional<Path> backup = migrator().migrateIfNecessary(database, "sa", "");

        // Format-2 file written by H2 2.1.214 is rejected by H2 2.5.252 (90048) and by
        // H2 1.4.200 (90030-200), but exported by H2 2.1.214 and imported by H2 2.5.252.
        assertTrue(backup.isPresent(), "format-2 file from v2.1.214 should be migrated");
        assertArrayEquals(originalBytes, Files.readAllBytes(backup.get()),
                "backup must contain the exact original bytes");
        try (Connection connection = openCurrent(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT player, amount FROM shop_transaction WHERE id = 1")) {
            assertTrue(rows.next());
            assertEquals("format-two-player", rows.getString("player"));
            assertEquals(42, rows.getInt("amount"));
            assertFalse(rows.next());
        }
        assertEquals(0, temporaryArtifacts().count(),
                "successful migration should remove temporary files");
        assertTrue(migrator().migrateIfNecessary(database, "sa", "").isEmpty(),
                "a migrated database must not be migrated again");
        assertEquals(1, backups().count(), "a retry must not create another backup");
    }

    private void createFormatTwoDatabaseWithV21214(Path database) throws Exception {
        Path resource = Path.of("target", "classes", "com", "theflood424k", "shoprevanced", "handler",
                "legacy-h2-21214.jar").toAbsolutePath();
        assertTrue(Files.isRegularFile(resource), "the isolated H2 2.1.214 test resource must be staged");
        Class<?> legacyDriverClass = null;
        try (URLClassLoader loader = new URLClassLoader(new URL[]{resource.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            legacyDriverClass = Class.forName("org.h2.Driver", true, loader);
            Driver legacyDriver = (Driver) legacyDriverClass.getMethod("load").invoke(null);
            Properties credentials = new Properties();
            credentials.setProperty("user", "sa");
            credentials.setProperty("password", "");
            try (Connection connection = legacyDriver.connect(
                    "jdbc:h2:" + database.toAbsolutePath() + ";MODE=MySQL", credentials);
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE shop_transaction "
                        + "(id INT AUTO_INCREMENT PRIMARY KEY, player VARCHAR(64), amount INT)");
                statement.execute("INSERT INTO shop_transaction(player, amount) VALUES('format-two-player', 42)");
            }
        } finally {
            if (legacyDriverClass != null) {
                legacyDriverClass.getMethod("unload").invoke(null);
            }
        }
        assertNoIsolatedH2DriverRegistered();
    }

    private LegacyH2Migrator migrator() {
        return new LegacyH2Migrator(Logger.getLogger(LegacyH2MigratorTest.class.getName()));
    }

    private void createLegacyDatabase(Path database) throws Exception {
        Path resource = Path.of("target", "classes", "com", "theflood424k", "shoprevanced", "handler",
                "legacy-h2.jar").toAbsolutePath();
        assertTrue(Files.isRegularFile(resource), "the isolated legacy H2 test resource must be staged");
        Class<?> legacyDriverClass = null;
        try (URLClassLoader loader = new URLClassLoader(new URL[]{resource.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            legacyDriverClass = Class.forName("org.h2.Driver", true, loader);
            Driver legacyDriver = (Driver) legacyDriverClass.getMethod("load").invoke(null);
            Properties credentials = new Properties();
            credentials.setProperty("user", "sa");
            credentials.setProperty("password", "");
            try (Connection connection = legacyDriver.connect(
                    "jdbc:h2:" + database.toAbsolutePath() + ";MODE=MySQL", credentials);
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE shop_transaction "
                        + "(id INT AUTO_INCREMENT PRIMARY KEY, player VARCHAR(64), amount INT)");
                statement.execute("INSERT INTO shop_transaction(player, amount) VALUES('legacy-player', 12)");
            }
        } finally {
            if (legacyDriverClass != null) {
                legacyDriverClass.getMethod("unload").invoke(null);
            }
        }
        assertNoIsolatedH2DriverRegistered();
    }

    private static void assertNoIsolatedH2DriverRegistered() {
        var drivers = DriverManager.getDrivers();
        while (drivers.hasMoreElements()) {
            Driver driver = drivers.nextElement();
            assertFalse("org.h2.Driver".equals(driver.getClass().getName())
                            && driver.getClass().getClassLoader() instanceof URLClassLoader,
                    "the isolated legacy H2 driver must not remain registered");
        }
    }

    private static Connection openCurrent(Path database) throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", "sa");
        credentials.setProperty("password", "");
        return DriverManager.getConnection("jdbc:h2:" + database.toAbsolutePath() + ";IFEXISTS=TRUE;MODE=MySQL",
                credentials);
    }

    private Path databaseFile(Path database) {
        return database.resolveSibling(database.getFileName() + ".mv.db");
    }

    private Stream<Path> backups() throws IOException {
        try (Stream<Path> files = Files.list(temporaryDirectory)) {
            return files.filter(path -> path.getFileName().toString().contains(".pre-h2-migration-")).toList().stream();
        }
    }

    private Stream<Path> temporaryArtifacts() throws IOException {
        try (Stream<Path> files = Files.list(temporaryDirectory)) {
            return files.filter(path -> path.getFileName().toString().contains(".h2-migration-")).toList().stream();
        }
    }
}
