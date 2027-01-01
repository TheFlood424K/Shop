package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.handler.DataUpgradeHandler.ConversionConflictException;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the schema migration and cross-backend conversion logic of {@link DataUpgradeHandler}
 * against real in-memory H2 databases in MySQL compatibility mode, matching the FILE backend.
 */
class DataUpgradeHandlerTest {

    @Test
    void freshDatabaseIsBaselinedAtCurrentSchemaVersion() throws SQLException, IOException {
        try (Connection conn = openDb("fresh")) {
            int version = DataUpgradeHandler.applyMigrations(conn, baselineScript());
            assertEquals(DataUpgradeHandler.CURRENT_SCHEMA_VERSION, version);
            assertEquals(1, countRows(conn, "shop_schema_version"));
            assertTrue(tableExists(conn, "shop_transaction"));
            assertTrue(tableExists(conn, "shop_action"));
        }
    }

    @Test
    void legacyDatabaseWithoutVersionTableIsBaselinedAndKeepsData() throws Exception {
        try (Connection conn = openDb("legacy")) {
            runStatements(conn, DataUpgradeHandler.splitStatements(baselineScript()));
            insertTransaction(conn, 42, "BUY", 12.5, 3, "STONE", null);

            int version = DataUpgradeHandler.applyMigrations(conn, baselineScript());

            assertEquals(DataUpgradeHandler.CURRENT_SCHEMA_VERSION, version);
            assertEquals(1, countRows(conn, "shop_transaction"));
            assertEquals(42, readSingleLong(conn, "SELECT id FROM shop_transaction"));
            assertEquals(1, countRows(conn, "shop_schema_version"));
        }
    }

    @Test
    void applyingMigrationsTwiceIsIdempotent() throws Exception {
        try (Connection conn = openDb("idempotent")) {
            DataUpgradeHandler.applyMigrations(conn, baselineScript());
            int version = DataUpgradeHandler.applyMigrations(conn, baselineScript());
            assertEquals(DataUpgradeHandler.CURRENT_SCHEMA_VERSION, version);
            assertEquals(1, countRows(conn, "shop_schema_version"));
        }
    }

    @Test
    void databaseWithNewerSchemaVersionIsLeftUntouched() throws Exception {
        try (Connection conn = openDb("newer")) {
            DataUpgradeHandler.applyMigrations(conn, baselineScript());
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("UPDATE shop_schema_version SET version = 99");
            }

            int version = DataUpgradeHandler.applyMigrations(conn, baselineScript());

            assertEquals(99, version);
            assertEquals(1, countRows(conn, "shop_schema_version"));
        }
    }

    @Test
    void conversionCopiesRowsAndPreservesIdsAndNulls() throws Exception {
        try (Connection source = openDb("convert-source"); Connection target = openDb("convert-target")) {
            runStatements(source, DataUpgradeHandler.splitStatements(baselineScript()));
            runStatements(target, DataUpgradeHandler.splitStatements(baselineScript()));
            insertTransaction(source, 7, "SELL", 3.25, 10, "DIAMOND", null);
            insertTransaction(source, 9, "BUY", 1.0, 2, "DIRT", "GRAVEL");
            insertAction(source, "p1", "o1", "s1", "world", 1, 2, 3, "BUY", 7L);
            insertAction(source, "p2", "o2", "s2", "world_nether", -4, 64, 100, "SELL", null);

            DataUpgradeHandler.ConversionResult result = DataUpgradeHandler.convertData(source, target);

            assertEquals(2, result.transactionsCopied());
            assertEquals(2, result.actionsCopied());
            try (Statement stmt = target.createStatement();
                 ResultSet rs = stmt.executeQuery(
                         "SELECT a.player_uuid, a.transaction_id, a.ts, t.id, t.t_type, t.price, t.amount, t.item, t.barter_item "
                                 + "FROM shop_action a LEFT JOIN shop_transaction t ON a.transaction_id = t.id ORDER BY a.player_uuid")) {
                assertTrue(rs.next());
                assertEquals("p1", rs.getString(1));
                assertEquals(7, rs.getLong(2));
                assertNotNull(rs.getTimestamp(3));
                assertEquals(7, rs.getLong(4));
                assertEquals("SELL", rs.getString(5));
                assertEquals(3.25, rs.getDouble(6), 0.0001);
                assertEquals(10, rs.getInt(7));
                assertEquals("DIAMOND", rs.getString(8));
                rs.getString(9);
                assertTrue(rs.wasNull());
                assertTrue(rs.next());
                assertEquals("p2", rs.getString(1));
                rs.getLong(2);
                assertTrue(rs.wasNull());
            }
            try (Statement stmt = target.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT barter_item FROM shop_transaction WHERE id = 9")) {
                assertTrue(rs.next());
                assertEquals("GRAVEL", rs.getString(1));
            }
            // Copy semantics: the source database keeps its rows.
            assertEquals(2, countRows(source, "shop_transaction"));
        }
    }

    @Test
    void conversionIntoNonEmptyTargetThrowsAndLeavesTargetUnchanged() throws Exception {
        try (Connection source = openDb("conflict-source"); Connection target = openDb("conflict-target")) {
            runStatements(source, DataUpgradeHandler.splitStatements(baselineScript()));
            runStatements(target, DataUpgradeHandler.splitStatements(baselineScript()));
            insertTransaction(source, 1, "BUY", 1.0, 1, "STONE", null);
            insertTransaction(target, 500, "SELL", 2.0, 1, "DIRT", null);

            assertThrows(ConversionConflictException.class, () -> DataUpgradeHandler.convertData(source, target));

            assertEquals(1, countRows(target, "shop_transaction"));
            assertEquals(0, countRows(target, "shop_action"));
            assertEquals(500, readSingleLong(target, "SELECT id FROM shop_transaction"));
        }
    }

    @Test
    void failedConversionFromDirtySourceLeavesTargetEmpty() throws Exception {
        try (Connection source = openDb("rollback-source"); Connection target = openDb("rollback-target")) {
            runStatements(source, DataUpgradeHandler.splitStatements(baselineScript()));
            runStatements(target, DataUpgradeHandler.splitStatements(baselineScript()));
            // Action referencing a transaction that does not exist in the source.
            try (Statement stmt = source.createStatement()) {
                stmt.execute("SET REFERENTIAL_INTEGRITY FALSE");
                stmt.execute("INSERT INTO shop_action (player_uuid, owner_uuid, shop_uuid, shop_world, shop_x, shop_y, shop_z, player_action, transaction_id) "
                        + "VALUES ('p', 'o', 's', 'world', 0, 0, 0, 'BUY', 12345)");
                stmt.execute("SET REFERENTIAL_INTEGRITY TRUE");
            }

            assertThrows(SQLException.class, () -> DataUpgradeHandler.convertData(source, target));

            assertEquals(0, countRows(target, "shop_transaction"));
            assertEquals(0, countRows(target, "shop_action"));
        }
    }

    @Test
    void dataLossVerificationFailsClosedOnCountMismatch() {
        assertThrows(SQLException.class, () -> DataUpgradeHandler.verifyNoDataLoss(3, 5, 2, 5));
        assertThrows(SQLException.class, () -> DataUpgradeHandler.verifyNoDataLoss(3, 5, 3, 4));
        assertDoesNotThrow(() -> DataUpgradeHandler.verifyNoDataLoss(3, 5, 3, 5));
    }

    @Test
    void readStatusReportsBackendVersionAndCounts() throws Exception {
        try (Connection conn = openDb("status")) {
            DataUpgradeHandler.applyMigrations(conn, baselineScript());
            insertTransaction(conn, 1, "BUY", 1.0, 1, "STONE", null);
            insertTransaction(conn, 2, "SELL", 2.0, 1, "DIRT", null);
            insertAction(conn, "p1", "o1", "s1", "world", 0, 0, 0, "BUY", 1L);

            DataUpgradeHandler.DbStatus status = DataUpgradeHandler.readStatus(conn, "FILE");

            assertEquals("FILE", status.backend());
            assertEquals(DataUpgradeHandler.CURRENT_SCHEMA_VERSION, status.schemaVersion());
            assertEquals(2, status.transactions());
            assertEquals(1, status.actions());
        }
    }

    @Test
    void validateConversionRejectsInvalidCombinations() {
        assertNotNull(DataUpgradeHandler.validateConversion("FILE", "FILE"));
        assertNotNull(DataUpgradeHandler.validateConversion("MYSQL", "MYSQL"));
        assertNotNull(DataUpgradeHandler.validateConversion("MARIADB", "MARIADB"));
        assertNotNull(DataUpgradeHandler.validateConversion("FILE", "SQLITE"));
        assertNotNull(DataUpgradeHandler.validateConversion("FILE", "OFF"));
        assertNotNull(DataUpgradeHandler.validateConversion("FILE", ""));
        assertNotNull(DataUpgradeHandler.validateConversion(null, "FILE"));
        assertNotNull(DataUpgradeHandler.validateConversion("MYSQL", "MARIADB"));
        assertNotNull(DataUpgradeHandler.validateConversion("MARIADB", "MYSQL"));
        assertNull(DataUpgradeHandler.validateConversion("FILE", "MYSQL"));
        assertNull(DataUpgradeHandler.validateConversion("FILE", "MARIADB"));
        assertNull(DataUpgradeHandler.validateConversion("MYSQL", "FILE"));
        assertNull(DataUpgradeHandler.validateConversion("MARIADB", "FILE"));
    }

    @Test
    void splitStatementsSkipsBlankFragments() {
        String[] statements = DataUpgradeHandler.splitStatements("CREATE TABLE a (id INT);;   ;\nCREATE TABLE b (id INT);");
        assertEquals(2, statements.length);
        assertEquals(0, DataUpgradeHandler.splitStatements("  ").length);
    }

    private Connection openDb(String name) throws SQLException {
        return DriverManager.getConnection("jdbc:h2:mem:" + name + ";MODE=MySQL");
    }

    private String baselineScript() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/dbsetup.sql")) {
            assertNotNull(in, "dbsetup.sql must be on the test classpath");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        }
    }

    private void runStatements(Connection conn, String[] statements) throws SQLException {
        for (String statement : statements) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute(statement);
            }
        }
    }

    private long countRows(Connection conn, String table) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private long readSingleLong(Connection conn, String query) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(query)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private boolean tableExists(Connection conn, String table) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_NAME) = ?")) {
            ps.setString(1, table.toUpperCase());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1) > 0;
            }
        }
    }

    private void insertTransaction(Connection conn, long id, String type, double price, int amount,
                                   String item, String barterItem) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO shop_transaction (id, t_type, price, amount, item, barter_item) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, id);
            ps.setString(2, type);
            ps.setDouble(3, price);
            ps.setInt(4, amount);
            ps.setString(5, item);
            if (barterItem == null) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, barterItem);
            }
            ps.executeUpdate();
        }
    }

    private void insertAction(Connection conn, String playerUuid, String ownerUuid, String shopUuid, String world,
                              int x, int y, int z, String action, Long transactionId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO shop_action (player_uuid, owner_uuid, shop_uuid, shop_world, shop_x, shop_y, shop_z, player_action, transaction_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, playerUuid);
            ps.setString(2, ownerUuid);
            ps.setString(3, shopUuid);
            ps.setString(4, world);
            ps.setInt(5, x);
            ps.setInt(6, y);
            ps.setInt(7, z);
            ps.setString(8, action);
            if (transactionId == null) {
                ps.setNull(9, Types.INTEGER);
            } else {
                ps.setLong(9, transactionId);
            }
            ps.executeUpdate();
        }
    }
}
