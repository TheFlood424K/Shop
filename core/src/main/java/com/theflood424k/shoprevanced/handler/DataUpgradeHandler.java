package com.theflood424k.shoprevanced.handler;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Schema upgrades and cross-backend data conversion for the ShopRevanced log database.
 *
 * <p>The log database layout is versioned through a {@code shop_schema_version} table. On startup
 * {@link #applyMigrations(Connection, String)} brings any database (fresh, legacy pre-versioning,
 * or current) up to {@link #CURRENT_SCHEMA_VERSION} using idempotent migrations. Legacy databases
 * that predate version tracking are baselined without touching their existing rows.</p>
 *
 * <p>{@link #convertData(Connection, Connection)} copies the full transaction and action history
 * from one backend into an empty target backend. It is pure JDBC so it can run on any scheduler
 * context without touching region-sensitive Bukkit state, which keeps it Folia-safe.</p>
 *
 * <p>This class is stateless and thread-safe; each method operates only on the connections passed
 * to it.</p>
 */
public final class DataUpgradeHandler {

    /**
     * The log database schema version produced by this plugin build. Databases stamped with a
     * higher version were created by a newer plugin and are left untouched.
     */
    public static final int CURRENT_SCHEMA_VERSION = 1;

    private static final String VERSION_TABLE = "shop_schema_version";
    private static final String TRANSACTIONS_TABLE = "shop_transaction";
    private static final String ACTIONS_TABLE = "shop_action";
    private static final int BATCH_SIZE = 500;

    private DataUpgradeHandler() {
    }

    /**
     * Log database backends supported by the conversion and status features.
     */
    public enum Backend {
        FILE, MYSQL, MARIADB;

        /**
         * Parses a configured backend name.
         *
         * @param value the raw configuration value (case-insensitive)
         * @return the matching backend, or null when the value is blank, {@code OFF}, or unknown
         */
        public static Backend parse(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            return switch (value.trim().toUpperCase(Locale.ROOT)) {
                case "FILE" -> FILE;
                case "MYSQL" -> MYSQL;
                case "MARIADB" -> MARIADB;
                default -> null;
            };
        }
    }

    /**
     * Outcome of a successful data conversion.
     *
     * @param transactionsCopied number of rows copied into the target {@code shop_transaction} table
     * @param actionsCopied      number of rows copied into the target {@code shop_action} table
     */
    public record ConversionResult(long transactionsCopied, long actionsCopied) {
    }

    /**
     * Snapshot of the current state of a log database.
     *
     * @param backend       backend label the status was read from
     * @param schemaVersion schema version stamped in the database
     * @param transactions  number of stored transactions
     * @param actions       number of stored actions
     */
    public record DbStatus(String backend, int schemaVersion, long transactions, long actions) {
    }

    /**
     * Thrown when a conversion target already contains log data, so copying would duplicate
     * or overwrite history. The target database is never modified when this is thrown.
     */
    public static class ConversionConflictException extends SQLException {

        /**
         * Creates a conflict exception describing the blocked conversion.
         *
         * @param targetTransactions rows already present in the target transaction table
         * @param targetActions      rows already present in the target action table
         */
        ConversionConflictException(long targetTransactions, long targetActions) {
            super("Target log database already contains data (" + targetTransactions + " transactions, "
                    + targetActions + " actions). Data conversion requires an empty target to prevent "
                    + "duplicated or lost history.");
        }
    }

    /**
     * A single schema migration step. Statements run in order; {@code version} is stamped into
     * the version table only after every statement succeeds, so a failed migration is retried on
     * the next startup.
     */
    private record Migration(int version, String[] statements) {
    }

    /**
     * Brings the log database to {@link #CURRENT_SCHEMA_VERSION}.
     *
     * <p>Fresh databases and legacy databases without a version table both flow through the same
     * idempotent baseline migration and are then stamped. Databases stamped newer than
     * {@link #CURRENT_SCHEMA_VERSION} are returned untouched so the caller can warn about a
     * downgrade.</p>
     *
     * @param conn              open connection to the log database
     * @param baselineScriptSql the baseline DDL script (the {@code dbsetup.sql} resource) whose
     *                          statements form migration 1
     * @return the schema version the database is at after this call
     * @throws SQLException if a migration statement or the version bookkeeping fails
     */
    public static int applyMigrations(Connection conn, String baselineScriptSql) throws SQLException {
        ensureVersionTable(conn);
        int currentVersion = readSchemaVersion(conn);
        if (currentVersion > CURRENT_SCHEMA_VERSION) {
            return currentVersion;
        }
        for (Migration migration : buildMigrations(baselineScriptSql)) {
            if (migration.version() <= currentVersion) {
                continue;
            }
            for (String statement : migration.statements()) {
                executeStatement(conn, statement);
            }
            stampVersion(conn, migration.version());
            currentVersion = migration.version();
        }
        return currentVersion;
    }

    /**
     * Copies the complete log history from a source database into an empty target database.
     *
     * <p>Transactions are copied first (preserving ids) so the foreign keys of copied actions stay
     * valid, then actions. The copy runs in a single transaction on the target: on any failure the
     * target is rolled back and left empty. Before committing, the copied transaction and action
     * counts are verified against the source database, so a mid-copy loss also rolls the target
     * back to empty instead of keeping partial history.</p>
     *
     * @param source connection to read history from
     * @param target connection to write history into; must already be migrated and empty
     * @return counts of copied transactions and actions
     * @throws ConversionConflictException if the target already contains log data
     * @throws SQLException                if reading or writing fails; the target is rolled back
     */
    public static ConversionResult convertData(Connection source, Connection target) throws SQLException {
        long targetTransactions = countRows(target, TRANSACTIONS_TABLE);
        long targetActions = countRows(target, ACTIONS_TABLE);
        if (targetTransactions > 0 || targetActions > 0) {
            throw new ConversionConflictException(targetTransactions, targetActions);
        }

        long sourceTransactions = countRows(source, TRANSACTIONS_TABLE);
        long sourceActions = countRows(source, ACTIONS_TABLE);

        boolean previousAutoCommit = target.getAutoCommit();
        target.setAutoCommit(false);
        long transactionsCopied;
        long actionsCopied;
        try {
            transactionsCopied = copyTransactions(source, target);
            actionsCopied = copyActions(source, target);
            verifyNoDataLoss(sourceTransactions, sourceActions, transactionsCopied, actionsCopied);
            target.commit();
        } catch (SQLException e) {
            target.rollback();
            throw e;
        } finally {
            target.setAutoCommit(previousAutoCommit);
        }
        return new ConversionResult(transactionsCopied, actionsCopied);
    }

    /**
     * Verifies that every row read from the source was written to the target before the copy is
     * committed. A mismatch means rows were lost or appeared mid-copy; the caller rolls the
     * target transaction back so no partial history is kept.
     *
     * @throws SQLException if the copied counts do not match the source counts
     */
    static void verifyNoDataLoss(long sourceTransactions, long sourceActions,
                                 long copiedTransactions, long copiedActions) throws SQLException {
        if (copiedTransactions != sourceTransactions || copiedActions != sourceActions) {
            throw new SQLException("Data loss verification failed: the source database contained "
                    + sourceTransactions + " transactions and " + sourceActions + " actions, but "
                    + copiedTransactions + " transactions and " + copiedActions + " actions were copied."
                    + " The target database was rolled back and left empty.");
        }
    }

    /**
     * Reads the current state of a log database.
     *
     * @param conn    open connection to a migrated log database
     * @param backend backend label to report in the status
     * @return the current schema version and row counts
     * @throws SQLException if the database cannot be read
     */
    public static DbStatus readStatus(Connection conn, String backend) throws SQLException {
        return new DbStatus(backend, readSchemaVersion(conn),
                countRows(conn, TRANSACTIONS_TABLE), countRows(conn, ACTIONS_TABLE));
    }

    /**
     * Validates a requested conversion before any connection is opened.
     *
     * @param targetType backend the data should be copied into (the active backend)
     * @param sourceType backend the data should be copied from
     * @return null when the conversion is allowed, otherwise a user-facing error message
     */
    public static String validateConversion(String targetType, String sourceType) {
        Backend target = Backend.parse(targetType);
        if (target == null) {
            return "Unknown target database type '" + targetType + "'. Supported types: FILE, MYSQL, MARIADB.";
        }
        Backend source = Backend.parse(sourceType);
        if (source == null) {
            return "Unknown source database type '" + sourceType
                    + "'. Data can be converted from FILE, MYSQL, or MARIADB.";
        }
        if (source == target) {
            return "The conversion source must differ from the current database type (" + target + ").";
        }
        if (source != Backend.FILE && target != Backend.FILE) {
            return "Converting directly between two remote databases is not supported. "
                    + "Convert through FILE instead, or use your database's dump and restore tools.";
        }
        return null;
    }

    private static List<Migration> buildMigrations(String baselineScriptSql) {
        List<Migration> migrations = new ArrayList<>();
        migrations.add(new Migration(1, splitStatements(baselineScriptSql)));
        return migrations;
    }

    private static void ensureVersionTable(Connection conn) throws SQLException {
        executeStatement(conn, "CREATE TABLE IF NOT EXISTS " + VERSION_TABLE + " (version INTEGER NOT NULL)");
    }

    /**
     * Reads the stamped schema version; returns 0 when the version table has no row yet.
     *
     * @throws SQLException if the version table is missing entirely or cannot be read
     */
    private static int readSchemaVersion(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT version FROM " + VERSION_TABLE)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static void stampVersion(Connection conn, int version) throws SQLException {
        try (PreparedStatement update = conn.prepareStatement("UPDATE " + VERSION_TABLE + " SET version = ?");
             PreparedStatement insert = conn.prepareStatement("INSERT INTO " + VERSION_TABLE + " (version) VALUES (?)")) {
            update.setInt(1, version);
            if (update.executeUpdate() == 0) {
                insert.setInt(1, version);
                insert.executeUpdate();
            }
        }
    }

    private static void executeStatement(Connection conn, String statement) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(statement)) {
            stmt.execute();
        }
    }

    /**
     * Splits a SQL script into individual statements the way {@code LogHandler} always has:
     * on {@code ;} boundaries, skipping blank statements. Statement text is kept verbatim
     * otherwise so comments inside statements survive.
     */
    static String[] splitStatements(String script) {
        if (script == null || script.isBlank()) {
            return new String[0];
        }
        return Arrays.stream(script.split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }

    private static long copyTransactions(Connection source, Connection target) throws SQLException {
        String insert = "INSERT INTO " + TRANSACTIONS_TABLE
                + " (id, t_type, price, amount, item, barter_item) VALUES (?, ?, ?, ?, ?, ?)";
        long copied = 0;
        try (Statement read = source.createStatement();
             ResultSet rs = read.executeQuery("SELECT id, t_type, price, amount, item, barter_item FROM "
                     + TRANSACTIONS_TABLE + " ORDER BY id");
             PreparedStatement write = target.prepareStatement(insert)) {
            int batched = 0;
            while (rs.next()) {
                write.setLong(1, rs.getLong("id"));
                write.setString(2, rs.getString("t_type"));
                write.setDouble(3, rs.getDouble("price"));
                write.setInt(4, rs.getInt("amount"));
                write.setString(5, rs.getString("item"));
                String barterItem = rs.getString("barter_item");
                if (rs.wasNull()) {
                    write.setNull(6, Types.VARCHAR);
                } else {
                    write.setString(6, barterItem);
                }
                write.addBatch();
                copied++;
                if (++batched >= BATCH_SIZE) {
                    write.executeBatch();
                    batched = 0;
                }
            }
            if (batched > 0) {
                write.executeBatch();
            }
        }
        return copied;
    }

    private static long copyActions(Connection source, Connection target) throws SQLException {
        String insert = "INSERT INTO " + ACTIONS_TABLE
                + " (ts, player_uuid, owner_uuid, shop_uuid, shop_world, shop_x, shop_y, shop_z, player_action, transaction_id)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        long copied = 0;
        try (Statement read = source.createStatement();
             ResultSet rs = read.executeQuery("SELECT ts, player_uuid, owner_uuid, shop_uuid, shop_world,"
                     + " shop_x, shop_y, shop_z, player_action, transaction_id FROM " + ACTIONS_TABLE);
             PreparedStatement write = target.prepareStatement(insert)) {
            int batched = 0;
            while (rs.next()) {
                Timestamp ts = rs.getTimestamp("ts");
                if (rs.wasNull()) {
                    write.setNull(1, Types.TIMESTAMP);
                } else {
                    write.setTimestamp(1, ts);
                }
                write.setString(2, rs.getString("player_uuid"));
                write.setString(3, rs.getString("owner_uuid"));
                write.setString(4, rs.getString("shop_uuid"));
                write.setString(5, rs.getString("shop_world"));
                write.setInt(6, rs.getInt("shop_x"));
                write.setInt(7, rs.getInt("shop_y"));
                write.setInt(8, rs.getInt("shop_z"));
                write.setString(9, rs.getString("player_action"));
                long transactionId = rs.getLong("transaction_id");
                if (rs.wasNull()) {
                    write.setNull(10, Types.INTEGER);
                } else {
                    write.setLong(10, transactionId);
                }
                write.addBatch();
                copied++;
                if (++batched >= BATCH_SIZE) {
                    write.executeBatch();
                    batched = 0;
                }
            }
            if (batched > 0) {
                write.executeBatch();
            }
        }
        return copied;
    }

    private static long countRows(Connection conn, String table) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
