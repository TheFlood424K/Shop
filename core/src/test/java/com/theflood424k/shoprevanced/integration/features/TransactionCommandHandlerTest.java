package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.handler.LogHandler;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.ShopActionType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
public class TransactionCommandHandlerTest extends BaseMockBukkitTest {

    private LogHandler getLogHandler() {
        return getPluginField("logHandler");
    }

    /**
     * Waits for the first non-blank message the player receives, draining chained async
     * work each round. The lookup chain schedules async tasks from within async
     * callbacks, and displayLookupResults sends blank spacer components, so a single
     * waitAsyncTasksFinished()/waitForNextMessage() pass can return a blank spacer or
     * miss undelivered chained work entirely.
     */
    private String waitForLookupMessage(PlayerMock player) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            getServer().getScheduler().waitAsyncTasksFinished();
            String message = player.nextMessage();
            if (message == null) {
                Component component = player.nextComponentMessage();
                if (component != null) {
                    message = LegacyComponentSerializer.legacy('§').serialize(component);
                }
            }
            if (message != null && !message.isBlank()) {
                return message;
            }
            if (message == null) {
                getServer().getScheduler().performTicks(1);
            }
        }
        return null;
    }

    @Test
    void commandShouldRequirePermission() {
        PlayerMock player = getServer().addPlayer();
        // Not op, no shop.operator permission

        var command = getServer().getCommandMap().getCommand("shoplookup");
        assertNotNull(command);
        boolean result = command.execute(player, "shoplookup", new String[]{"Notch"});
        assertTrue(result);

        String message = waitForNextMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("do not have permission"), "Should deny permission: " + message);
    }

    @Test
    void commandShouldShowUsageWhenNoArgs() {
        PlayerMock player = getServer().addPlayer();
        player.setOp(true);

        var command = getServer().getCommandMap().getCommand("shoplookup");
        assertNotNull(command);
        boolean result = command.execute(player, "shoplookup", new String[]{});
        assertTrue(result);

        String message = waitForNextMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("Usage"), "Should show usage: " + message);
    }

    @Test
    void commandShouldLookupTransactions() {
        PlayerMock player = getServer().addPlayer();
        player.setOp(true);

        // Look up transactions for an owner with no data - should say no transactions found
        var command = getServer().getCommandMap().getCommand("shoplookup");
        assertNotNull(command);
        boolean result = command.execute(player, "shoplookup", new String[]{"Notch"});
        assertTrue(result);

        String message = waitForLookupMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("No transactions found"), "Should say no transactions found: " + message);
    }

    @Test
    void commandShouldLookupTransactionsByOwnerName() {
        PlayerMock owner = getServer().addPlayer("ShopOwner");
        PlayerMock player = getServer().addPlayer();
        player.setOp(true);

        LogHandlerTransactionLookupTest.insertTransaction(getLogHandler(), owner.getUniqueId(),
                UUID.randomUUID(), "BuyerOne", ShopActionType.TRANSACT, 4.5, 2);

        var command = getServer().getCommandMap().getCommand("shoplookup");
        assertNotNull(command);
        boolean result = command.execute(player, "shoplookup", new String[]{"ShopOwner"});
        assertTrue(result);

        String message = waitForLookupMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("Transactions for ShopOwner"),
                "Owner name should resolve to the owner's transactions: " + message);
    }

    @Test
    void commandShouldSayNoTransactionsWhenOwnerNameUnresolved() {
        PlayerMock player = getServer().addPlayer();
        player.setOp(true);

        var command = getServer().getCommandMap().getCommand("shoplookup");
        assertNotNull(command);
        boolean result = command.execute(player, "shoplookup", new String[]{"NoSuchPlayerName"});
        assertTrue(result);

        String message = waitForLookupMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("No transactions found"),
                "An owner name that matches no player should report no transactions: " + message);
    }

    @Test
    void commandShouldBeRegistered() {
        assertNotNull(getServer().getCommandMap().getCommand("shoplookup"),
                "shoplookup command should be registered in command map");
    }
}
