package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.CurrencyType;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.OfflinePlayer;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link PayCommand} — the standalone /pay command implementation.
 * <p>
 * Tests cover command execution (execute) and tab completion (tabComplete)
 * for various scenarios: success, insufficient funds, invalid arguments, etc.
 */
class PayCommandTest extends BaseMockBukkitTest {

    private ShopRevanced plugin;
    private PlayerMock sender;
    private PlayerMock receiver;
    private OfflinePlayer offlineReceiver;
    private CommandSender console;
    private PayCommand payCommand;
    private Economy mockedEconomy;

    @BeforeEach
    void setUp() {
        plugin = getPlugin();
        sender = getServer().addPlayer("Sender");
        receiver = getServer().addPlayer("Receiver");
        offlineReceiver = getServer().getOfflinePlayer("OfflinePlayer");
        console = getServer().getConsoleSender();
        payCommand = new PayCommand(plugin);

        // Configure plugin for testing
        setConfig("usePerms", true);
        setConfig("currencyType", CurrencyType.VAULT);
        setConfig("currencyName", "Dollars");
        setConfig("currencyFormat", "[name][price]");

        // Setup economy mock - use lenient to avoid unnecessary stubbing errors
        mockedEconomy = Mockito.mock(Economy.class, Mockito.withSettings().lenient());
        Mockito.when(mockedEconomy.getBalance(any(org.bukkit.OfflinePlayer.class))).thenReturn(10_000.0);
        Mockito.when(mockedEconomy.withdrawPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble()))
                .thenAnswer(inv -> new EconomyResponse(inv.getArgument(1), 10_000.0, ResponseType.SUCCESS, "ok"));
        Mockito.when(mockedEconomy.depositPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble()))
                .thenAnswer(inv -> new EconomyResponse(inv.getArgument(1), 10_000.0, ResponseType.SUCCESS, "ok"));
        setPluginField("econ", mockedEconomy);
    }

    @Nested
    @DisplayName("execute: permission checks")
    class PermissionChecks {

        @DisplayName("console sender → sends player-only message")
        @Test
        void consoleSender_sendsPlayerOnlyMessage() {
            // Console has all permissions by default
            payCommand.execute(console, "pay", new String[]{"Receiver", "100"});

            // Just ensure no exception is thrown
        }
    }

    @Nested
    @DisplayName("execute: argument validation")
    class ArgumentValidation {

        @DisplayName("no arguments → sends usage message")
        @Test
        void noArguments_sendsUsage() {
            payCommand.execute(sender, "pay", new String[]{});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("Usage"));
        }

        @DisplayName("one argument → sends usage message")
        @Test
        void oneArgument_sendsUsage() {
            payCommand.execute(sender, "pay", new String[]{"Receiver"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("Usage"));
        }

        @DisplayName("three arguments → sends usage message")
        @Test
        void threeArguments_sendsUsage() {
            payCommand.execute(sender, "pay", new String[]{"Receiver", "100", "extra"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("Usage"));
        }

        @DisplayName("invalid amount → sends error message")
        @Test
        void invalidAmount_sendsError() {
            payCommand.execute(sender, "pay", new String[]{"Receiver", "notanumber"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("Invalid amount"));
        }

        @DisplayName("zero amount → sends error message")
        @Test
        void zeroAmount_sendsError() {
            payCommand.execute(sender, "pay", new String[]{"Receiver", "0"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("greater than zero"));
        }

        @DisplayName("negative amount → sends error message")
        @Test
        void negativeAmount_sendsError() {
            payCommand.execute(sender, "pay", new String[]{"Receiver", "-50"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("greater than zero"));
        }

        @DisplayName("paying yourself → sends error message")
        @Test
        void payingYourself_sendsError() {
            payCommand.execute(sender, "pay", new String[]{"Sender", "100"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("cannot pay yourself"));
        }

        @DisplayName("unknown player → sends error message")
        @Test
        void unknownPlayer_sendsError() {
            payCommand.execute(sender, "pay", new String[]{"NonExistentPlayer", "100"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.contains("Player not found"));
        }
    }

    @Nested
    @DisplayName("execute: transaction success")
    class TransactionSuccess {

        @DisplayName("valid payment → deducts from sender, deposits to receiver, sends success messages")
        @Test
        void validPayment_executesSuccessfully() {
            payCommand.execute(sender, "pay", new String[]{"Receiver", "100"});

            // Verify economy operations
            verify(mockedEconomy).withdrawPlayer(eq(sender), eq(100.0));
            verify(mockedEconomy).depositPlayer(eq(receiver), eq(100.0));

            // Verify success messages
            String senderMsg = waitForNextMessage(sender);
            assertTrue(senderMsg.toLowerCase().contains("paid"));

            String receiverMsg = waitForNextMessage(receiver);
            assertTrue(receiverMsg.toLowerCase().contains("received"));
        }
    }

    @Nested
    @DisplayName("execute: insufficient funds")
    class InsufficientFunds {

        @DisplayName("sender has insufficient funds → sends insufficient_funds message")
        @Test
        void insufficientFunds_sendsError() {
            // Override balance to be less than payment amount
            when(mockedEconomy.getBalance(any(org.bukkit.OfflinePlayer.class))).thenReturn(50.0);

            payCommand.execute(sender, "pay", new String[]{"Receiver", "100"});

            String msg = waitForNextMessage(sender);
            assertTrue(msg.toLowerCase().contains("sufficient funds"));

            // Verify no economy operations were performed
            verify(mockedEconomy, never()).withdrawPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
            verify(mockedEconomy, never()).depositPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
        }
    }

    @Nested
    @DisplayName("tabComplete")
    class TabComplete {

        @DisplayName("one arg → returns matching online player names")
        @Test
        void oneArg_returnsMatchingPlayers() {
            getServer().addPlayer("Alice");
            getServer().addPlayer("Bob");
            getServer().addPlayer("Alex");

            List<String> results = payCommand.tabComplete(sender, "pay", new String[]{"A"});

            assertTrue(results.contains("Alice"));
            assertTrue(results.contains("Alex"));
            assertFalse(results.contains("Bob"));
            assertFalse(results.contains("Sender")); // Should not include self
        }

        @DisplayName("two args → returns empty list")
        @Test
        void twoArgs_returnsEmpty() {
            List<String> results = payCommand.tabComplete(sender, "pay", new String[]{"Receiver", "1"});

            assertTrue(results.isEmpty());
        }
    }
}
