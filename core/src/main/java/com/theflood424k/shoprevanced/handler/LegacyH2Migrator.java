package com.theflood424k.shoprevanced.handler;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Exports a legacy H2 database with its original driver before importing it with the bundled driver. */
final class LegacyH2Migrator {

    private static final int UNSUPPORTED_FILE_VERSION = 90048;
    private static final String LEGACY_DRIVER_RESOURCE = "/com/theflood424k/shoprevanced/handler/legacy-h2.jar";
    private static final String LEGACY_DRIVER_21214_RESOURCE = "/com/theflood424k/shoprevanced/handler/legacy-h2-21214.jar";
    private static final String LEGACY_DRIVER_21214_CLASS = "org.h2.Driver";
    private static final DateTimeFormatter BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Logger logger;

    LegacyH2Migrator(Logger logger) {
        this.logger = logger;
    }

    Optional<Path> migrateIfNecessary(Path databasePath, String username, String password)
            throws SQLException, IOException {
        Path databaseFile = databasePath.toAbsolutePath().normalize().resolveSibling(
                databasePath.getFileName() + ".mv.db");
        Path marker = sibling(databaseFile, ".h2-migration-in-progress");
        Properties credentials = credentials(username, password);

        recoverInterruptedMigration(databaseFile, marker);
        if (!Files.exists(databaseFile)) {
            return Optional.empty();
        }

        Files.createDirectories(databaseFile.getParent());
        Path temporaryDirectory = Files.createTempDirectory(databaseFile.getParent(),
                databaseFile.getFileName() + ".h2-migration-");
        Path backup = availableBackupPath(databaseFile);
        Path pristine = temporaryDirectory.resolve("original.snapshot");
        boolean originalMoved = false;
        boolean originalSafe = false;
        boolean journalCompleted = false;
        try {
            Files.write(marker, List.of(backup.toString(), temporaryDirectory.toString()), StandardCharsets.UTF_8);
            copyThenPublish(databaseFile, pristine, temporaryDirectory.resolve("original.snapshot.partial"));
            Path probeDatabase = temporaryDirectory.resolve("probe");
            copyThenPublish(pristine, probeDatabase.resolveSibling("probe.mv.db"),
                    temporaryDirectory.resolve("probe.mv.db.partial"));

            try (Connection connection = openCurrent(probeDatabase, credentials, true)) {
                if (!connection.isValid(2)) {
                    throw new SQLException("The existing H2 database did not pass its connection validation.");
                }
                originalSafe = true;
                Files.deleteIfExists(marker);
                journalCompleted = true;
                return Optional.empty();
            } catch (SQLException exception) {
                if (!isUnsupportedFileVersion(exception)) {
                    throw exception;
                }
            }

            copyThenPublish(pristine, backup, temporaryDirectory.resolve("backup.mv.db.partial"));
            logger.info("Detected a legacy H2 transaction database. Creating a portable SQL export before upgrading it.");
            Path script = temporaryDirectory.resolve("legacy-export.sql");
            Path importedDatabase = temporaryDirectory.resolve("imported");
            Path exportDatabase = temporaryDirectory.resolve("legacy-export");
            copyThenPublish(pristine, exportDatabase.resolveSibling("legacy-export.mv.db"),
                    temporaryDirectory.resolve("legacy-export.mv.db.partial"));
            exportLegacyDatabase(exportDatabase, credentials, temporaryDirectory, script);
            importCurrentDatabase(importedDatabase, credentials, script);
            Path importedFile = importedDatabase.resolveSibling(importedDatabase.getFileName() + ".mv.db");
            if (!Files.exists(importedFile)) {
                throw new IOException("The migrated H2 database file was not created.");
            }

            // Verify the imported database before touching the original, so a bad import
            // never puts the original database at risk. The original is only moved aside
            // after the migrated copy has passed validation.
            verifyCurrentDatabase(importedDatabase, credentials);

            move(databaseFile, temporaryDirectory.resolve("replaced-original.mv.db"));
            originalMoved = true;
            move(importedFile, databaseFile);

            originalSafe = true;
            Files.deleteIfExists(marker);
            journalCompleted = true;
            logger.info("Legacy H2 migration completed successfully. The original database is preserved at "
                    + backup + ".");
            return Optional.of(backup);
        } catch (SQLException | IOException | RuntimeException exception) {
            try {
                rollback(databaseFile, pristine, temporaryDirectory, originalMoved);
                originalSafe = true;
                Files.deleteIfExists(marker);
                journalCompleted = true;
            } catch (IOException rollbackException) {
                exception.addSuppressed(rollbackException);
            }
            throw exception;
        } finally {
            if (journalCompleted) {
                cleanupTemporaryDirectory(temporaryDirectory);
            } else if (originalSafe) {
                logger.warning("The H2 migration did not complete its journal. Recovery information is retained at "
                        + marker + "; database logging must remain disabled until recovery succeeds.");
            } else {
                logger.severe("The H2 migration did not restore the original database. Recovery information is retained at "
                        + marker + "; do not delete the backup or restart with database logging enabled.");
            }
        }
    }

    private void recoverInterruptedMigration(Path databaseFile, Path marker) throws IOException {
        if (!Files.exists(marker)) {
            return;
        }
        List<String> journal = Files.readAllLines(marker, StandardCharsets.UTF_8);
        if (journal.size() != 2) {
            throw new IOException("Invalid H2 migration journal at " + marker
                    + ". Restore the timestamped backup manually before enabling database logging.");
        }
        Path backup = validatedJournalPath(journal.get(0), databaseFile, ".pre-h2-migration-");
        Path temporaryDirectory = validatedJournalPath(journal.get(1), databaseFile, ".h2-migration-");
        Path pristine = temporaryDirectory.resolve("original.snapshot");
        if (Files.exists(pristine)) {
            restoreOriginal(pristine, databaseFile, temporaryDirectory.resolve("recovered.mv.db"));
            logger.warning("Restored the original H2 database after an interrupted migration: " + databaseFile);
        } else if (Files.exists(backup)) {
            restoreOriginal(backup, databaseFile, temporaryDirectory.resolve("recovered-backup.mv.db"));
            logger.warning("Restored the original H2 database from its backup after an interrupted migration: "
                    + databaseFile);
        } else if (!Files.exists(databaseFile)) {
            throw new IOException("The H2 migration journal names neither a readable safety snapshot nor a backup: "
                    + backup);
        } else {
            logger.info("No completed H2 snapshot was published before interruption; the existing database is untouched.");
        }
        Files.deleteIfExists(marker);
        deleteRecursively(temporaryDirectory);
    }

    private void cleanupTemporaryDirectory(Path temporaryDirectory) {
        try {
            deleteRecursively(temporaryDirectory);
        } catch (IOException exception) {
            logger.log(java.util.logging.Level.WARNING,
                    "H2 migration finished, but temporary migration files could not be fully cleaned up.", exception);
        }
    }

    private void exportLegacyDatabase(Path databasePath, Properties credentials,
                                      Path temporaryDirectory, Path script) throws SQLException, IOException {
        // Try each available legacy export driver in order. H2 2.1.214 (v1.10.1's version)
        // can open format-2 files written by the 2.1.x line that the bundled 2.5.252 driver
        // rejects with 90048. H2 1.4.200 handles format-1 legacy files. The first driver
        // that successfully exports wins; the SQL script is then imported by the current driver.
        List<String> driverResources = List.of(LEGACY_DRIVER_21214_RESOURCE, LEGACY_DRIVER_RESOURCE);
        SQLException lastException = null;
        for (String resource : driverResources) {
            try {
                exportWithDriver(resource, databasePath, credentials, temporaryDirectory, script);
                return; // export succeeded
            } catch (SQLException exception) {
                lastException = exception;
                logger.fine(() -> "Legacy H2 export driver " + resource + " failed: " + exception.getMessage());
            }
        }
        throw lastException != null
                ? new SQLException("No available legacy H2 driver could export the database.", lastException)
                : new SQLException("No legacy H2 export driver is available.");
    }

    private void exportWithDriver(String driverResource, Path databasePath, Properties credentials,
                                  Path temporaryDirectory, Path script) throws SQLException, IOException {
        Path driverJar = temporaryDirectory.resolve(driverResource.replace('/', '-'));
        try (InputStream resource = LegacyH2Migrator.class.getResourceAsStream(driverResource)) {
            if (resource == null) {
                throw new IOException("The bundled legacy H2 migration driver is missing: " + driverResource
                        + ". Reinstall the complete Shop JAR.");
            }
            Files.copy(resource, driverJar);
        }

        URL[] classpath = {driverJar.toUri().toURL()};
        Class<?> legacyDriverClass = null;
        try (URLClassLoader loader = new URLClassLoader(classpath, ClassLoader.getPlatformClassLoader())) {
            Driver legacyDriver;
            try {
                legacyDriverClass = Class.forName(LEGACY_DRIVER_21214_CLASS, true, loader);
                legacyDriver = (Driver) legacyDriverClass.getMethod("load").invoke(null);
            } catch (ReflectiveOperationException | ClassCastException exception) {
                throw new SQLException("Could not initialize the isolated legacy H2 driver.", exception);
            }
            try (Connection connection = legacyDriver.connect(jdbcUrl(databasePath, true), credentials);
                 PreparedStatement statement = connection.prepareStatement("SCRIPT TO ?")) {
                statement.setString(1, script.toAbsolutePath().normalize().toString());
                statement.execute();
            }
        } finally {
            if (legacyDriverClass != null) {
                try {
                    legacyDriverClass.getMethod("unload").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    logger.log(java.util.logging.Level.WARNING,
                            "Could not unload the isolated legacy H2 driver.", exception);
                }
            }
        }
    }

    private void importCurrentDatabase(Path importedDatabase, Properties credentials, Path script) throws SQLException {
        try (Connection connection = openCurrent(importedDatabase, credentials, false);
             PreparedStatement statement = connection.prepareStatement("RUNSCRIPT FROM ?")) {
            statement.setString(1, script.toAbsolutePath().normalize().toString());
            statement.execute();
            if (!connection.isValid(2)) {
                throw new SQLException("The temporary migrated H2 database did not pass connection validation.");
            }
        }
    }

    private void verifyCurrentDatabase(Path databasePath, Properties credentials) throws SQLException {
        try (Connection connection = openCurrent(databasePath, credentials, true);
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC'")) {
            if (!result.next()) {
                throw new SQLException("Could not verify the migrated H2 database schema.");
            }
        }
    }

    private static Connection openCurrent(Path databasePath, Properties credentials, boolean ifExists)
            throws SQLException {
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException exception) {
            throw new SQLException("The bundled H2 driver is missing.", exception);
        }
        return DriverManager.getConnection(jdbcUrl(databasePath, ifExists) + ";MODE=MySQL", credentials);
    }

    private static String jdbcUrl(Path databasePath, boolean ifExists) {
        return "jdbc:h2:" + databasePath.toAbsolutePath().normalize() + (ifExists ? ";IFEXISTS=TRUE" : "");
    }

    private static Properties credentials(String username, String password) {
        Properties credentials = new Properties();
        credentials.setProperty("user", username == null ? "sa" : username);
        credentials.setProperty("password", password == null ? "" : password);
        return credentials;
    }

    private static void rollback(Path databaseFile, Path pristine, Path temporaryDirectory,
                                 boolean originalMoved) throws IOException {
        if (!Files.exists(pristine)) {
            return;
        }
        if (originalMoved && Files.exists(databaseFile)) {
            move(databaseFile, temporaryDirectory.resolve("failed-import.mv.db"));
        }
        restoreOriginal(pristine, databaseFile, temporaryDirectory.resolve("rollback.mv.db"));
    }

    private static void restoreOriginal(Path pristine, Path databaseFile, Path stagingFile) throws IOException {
        Files.copy(pristine, stagingFile, StandardCopyOption.REPLACE_EXISTING);
        moveReplacing(stagingFile, databaseFile);
    }

    private static void copyThenPublish(Path source, Path target, Path stagingFile) throws IOException {
        Files.copy(source, stagingFile, StandardCopyOption.REPLACE_EXISTING);
        moveReplacing(stagingFile, target);
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path availableBackupPath(Path databaseFile) {
        String timestamp = BACKUP_TIMESTAMP.format(LocalDateTime.now());
        Path candidate = sibling(databaseFile, ".pre-h2-migration-" + timestamp);
        int suffix = 1;
        while (Files.exists(candidate)) {
            candidate = sibling(databaseFile, ".pre-h2-migration-" + timestamp + "-" + suffix++);
        }
        return candidate;
    }

    private static Path validatedJournalPath(String value, Path databaseFile, String requiredNamePart)
            throws IOException {
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!databaseFile.getParent().equals(path.getParent())
                || !path.getFileName().toString().startsWith(databaseFile.getFileName() + requiredNamePart)) {
            throw new IOException("Unsafe path in H2 migration journal: " + path);
        }
        return path;
    }

    private static Path sibling(Path databaseFile, String suffix) {
        return databaseFile.resolveSibling(databaseFile.getFileName() + suffix);
    }

    private static void move(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, destination);
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        List<Path> paths;
        try (Stream<Path> stream = Files.walk(directory)) {
            paths = stream.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.deleteIfExists(path);
        }
    }

    static boolean isUnsupportedFileVersion(Throwable error) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        while (error != null && visited.add(error)) {
            if (error instanceof SQLException sqlException) {
                if (sqlException.getErrorCode() == UNSUPPORTED_FILE_VERSION) {
                    return true;
                }
                if (isUnsupportedFileVersion(sqlException.getNextException())) {
                    return true;
                }
            }
            error = error.getCause();
        }
        return false;
    }
}
