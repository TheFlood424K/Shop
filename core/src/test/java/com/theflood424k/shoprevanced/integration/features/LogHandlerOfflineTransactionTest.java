package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.handler.LogHandler;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.OfflineTransactions;
import com.theflood424k.shoprevanced.util.UtilMethods;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
class LogHandlerOfflineTransactionTest extends BaseMockBukkitTest {

    @Test
    void unreadableRowsDoNotDiscardValidOfflineHistory() throws Exception {
        LogHandler handler = getPlugin().getLogHandler();
        assertTrue(handler.isEnabled());
        Field dataSourceField = LogHandler.class.getDeclaredField("dataSource");
        dataSourceField.setAccessible(true);
        HikariDataSource dataSource = (HikariDataSource) dataSourceField.get(handler);
        UUID owner = UUID.randomUUID();
        UUID purchaser = UUID.randomUUID();
        getServer().addSimpleWorld("offline-log-world");
        String validItem = UtilMethods.itemStackToBase64(new ItemStack(Material.DIAMOND, 2));

        try (Connection connection = dataSource.getConnection()) {
            insertTransaction(connection, owner, purchaser, validItem, 2, 3.0);
            insertTransaction(connection, owner, purchaser, "not-base64", 1, 100.0);
            insertTransaction(connection, owner, purchaser, validItem, 1, 5.0);
        }

        OfflineTransactions transactions = new OfflineTransactions(owner, 0);
        getServer().getScheduler().waitAsyncTasksFinished();
        getServer().getScheduler().performTicks(2);

        assertFalse(transactions.isCalculating());
        assertEquals(2, transactions.getNumTransactions());
        assertEquals(8.0, transactions.getTotalProfit());
        assertEquals(0.0, transactions.getTotalSpent());
        assertEquals(3, transactions.getItemsSold().values().stream().mapToInt(Integer::intValue).sum());
    }

    private static void insertTransaction(Connection connection, UUID owner, UUID purchaser,
                                          String encodedItem, int amount, double price) throws Exception {
        long transactionId;
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO shop_transaction (t_type, price, amount, item, barter_item) VALUES('SELL', ?, ?, ?, NULL)",
                Statement.RETURN_GENERATED_KEYS)) {
            statement.setDouble(1, price);
            statement.setInt(2, amount);
            statement.setString(3, encodedItem);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next());
                transactionId = keys.getLong(1);
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO shop_action(ts, player_uuid, owner_uuid, shop_uuid, player_action, transaction_id, shop_world, shop_x, shop_y, shop_z) "
                        + "VALUES(?, ?, ?, ?, 'TRANSACT', ?, 'offline-log-world', 0, 64, 0)")) {
            statement.setTimestamp(1, new Timestamp(System.currentTimeMillis()));
            statement.setString(2, purchaser.toString());
            statement.setString(3, owner.toString());
            statement.setString(4, UUID.randomUUID().toString());
            statement.setLong(5, transactionId);
            statement.executeUpdate();
        }
    }
}
