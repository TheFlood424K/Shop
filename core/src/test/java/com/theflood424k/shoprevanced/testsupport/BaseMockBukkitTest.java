package com.theflood424k.shoprevanced.testsupport;

import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import java.util.Collections;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.debug.DebugBridge;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.util.CurrencyType;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import com.theflood424k.shoprevanced.util.ShopRevancedCreationUtil;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.mockito.internal.util.MockUtil;

/**
 * Base class for MockBukkit based tests.
 * <p>
 * Brings up a single {@link ServerMock} once per test-class and tears it down afterwards.
 * Sub-classes can call {@link #getServer()} or {@link #getPlugin()}.
 * Example usage:
public class PluginLoadTest extends BaseMockBukkitTest {
    @Test
    void pluginShouldEnable() {
        assertNotNull(getPlugin(), "Plugin should be loaded by MockBukkit");
        assertTrue(getPlugin().isEnabled(), "Plugin should be enabled inside MockBukkit environment");
    }
}
 */
public abstract class BaseMockBukkitTest {

    private static ServerMock server;
    private static ShopRevanced plugin;

    @BeforeEach
    void initServer() {
        PlayerHeadCache.resetForTesting();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> Optional.empty());
        server = MockBukkit.mock();
        plugin = MockBukkit.load(ShopRevanced.class);

        server.getScheduler().waitAsyncTasksFinished();

        setConfig("checkUpdates", false);
        // setRawConfig("logging.type", "OFF"); // happens after the plugin is loaded so kinda useless...
        // Disable displays to avoid NMS/NBT code paths in tests
        setConfig("displayType", DisplayType.NONE);
        // No cooldown between ShopRevanced creations to allow us to create multiple. We can change this in tests if needed.
        // Debug tooling moved out of the production jar; tests install a lightweight seam implementation directly.
        DebugBridge.setSettings(new TestDebugSettings(0));

        // Disable floating create text so creation dialogs are sent via chat (MockBukkit can't render tag entities)
        setRawConfig("displayFloatingCreateText", "false");
        // Test worlds can opt into a chunk auto-load patch via addSimpleWorldPatched(name)
    }

    @AfterEach
    void tearDownServer() {
        try {
            // Must disable, otherwise shutdown is slow at test end
            if (server != null) {
                server.getScheduler().waitAsyncTasksFinished();
            }
            if (plugin != null) {
                plugin.onDisable();
            }
        } finally {
            // Always unmock to avoid "Already mocking" cascade in subsequent tests
            MockBukkit.unmock();
            PlayerHeadCache.resetForTesting();
            server = null;
            plugin = null;
        }
    }

    protected ServerMock getServer() {
        return server;
    }

    protected ShopRevanced getPlugin() {
        return plugin;
    }

    // ---------- Test tooling helpers ----------
    protected static void sendChatMessage(PlayerMock player, String message) {
        AsyncPlayerChatEvent amountEvent = new AsyncPlayerChatEvent(true, player, message, Collections.emptySet());
        try {
            server.getScheduler().executeAsyncEvent(amountEvent).get();
        } catch (Error | Exception e) {
            throw new RuntimeException("Failed to send chat message", e);
        }
    }

    protected static String waitForNextMessage(PlayerMock player) {
        String nextMessage = null;
        int attempts = 0;
        while (nextMessage == null && attempts < 1000) {
            nextMessage = player.nextMessage();
            if (nextMessage == null) {
                // Also check for Adventure Component messages (sent via sendMessage(Component))
                Component component = player.nextComponentMessage();
                if (component != null) {
                    // Serialize with '§' color char to match legacy test assertions
                    nextMessage = LegacyComponentSerializer.legacy('§').serialize(component);
                }
            }
            if (nextMessage == null) {
                server.getScheduler().performTicks(1);
                attempts++;
            }
        }
        System.out.println("ticks: " + attempts + ", message: `" + nextMessage + "`");
        return nextMessage;
    }

    protected static void setRawConfig(String fieldName, String value) {
        plugin.getConfig().set(fieldName, value);
    }

    protected static <T> T getPluginField(String fieldName) {
        try {
            var field = ShopRevanced.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return (T) field.get(plugin);
        } catch (Exception e) {
            throw new RuntimeException("Failed to get field '" + fieldName + "' on ShopRevanced", e);
        }
    }

    protected static void setPluginField(String fieldName, Object value) {
        try {
            var field = ShopRevanced.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(plugin, value);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set field '" + fieldName + "' on ShopRevanced", e);
        }
    }

    protected static void setConfig(String fieldName, Object value) {
        setPluginField(fieldName, value);
    }

    protected static void setConfig(String fieldName, boolean value) {
        setPluginField(fieldName, value);
    }

    protected static void setConfig(String fieldName, int value) {
        setPluginField(fieldName, value);
    }

    protected static void setConfig(String fieldName, double value) {
        setPluginField(fieldName, value);
    }

    protected static <E extends Enum<E>> void setConfig(String fieldName, E value) {
        setPluginField(fieldName, value);
    }

    // Allow tests to stub calculateBlockFaceForSign to avoid MockBukkit material checks
    protected static void stubCalculateBlockFaceForSign(BlockFace face) {
        ShopRevancedCreationUtil original = getPluginField("shopRevancedCreationUtil");
        if (original != null && !MockUtil.isMock(original)) {
            ShopRevancedCreationUtil spy = Mockito.spy(original);
            Mockito.doReturn(face).when(spy).calculateBlockFaceForSign(Mockito.any(), Mockito.any(), Mockito.any());
            setPluginField("shopRevancedCreationUtil", spy);
        }
    }
    protected static void setupEconomy() {
        // Inject Economy mock if Vault currency is enabled
        if (plugin.getCurrencyType() == CurrencyType.VAULT) {
            Economy mockedEconomy = Mockito.mock(Economy.class);
            Mockito.when(mockedEconomy.getBalance(Mockito.any(org.bukkit.OfflinePlayer.class))).thenReturn(10_000.0);
            Mockito.when(mockedEconomy.withdrawPlayer(Mockito.any(org.bukkit.OfflinePlayer.class), Mockito.anyDouble()))
                    .thenAnswer(inv -> new EconomyResponse(inv.getArgument(1), 10_000.0, ResponseType.SUCCESS, "ok"));
            Mockito.when(mockedEconomy.depositPlayer(Mockito.any(org.bukkit.OfflinePlayer.class), Mockito.anyDouble()))
                    .thenAnswer(inv -> new EconomyResponse(inv.getArgument(1), 10_000.0, ResponseType.SUCCESS, "ok"));
            setPluginField("econ", mockedEconomy);
        } 
    }

    // ---------- World helpers to simulate Bukkit's implicit chunk loading ----------
    /**
     * Creates a WorldMock and returns a spy that auto-loads chunks on common accessors
     * (getBlockAt, getChunkAt). Tests should prefer this over server.addSimpleWorld(...)
     * when verifying chunk-load behavior.
     * This can be removed once we have pulled our changes into MockBukkit.
     */
    protected WorldMock addSimpleWorldPatched(String name) {
        WorldMock world = getServer().addSimpleWorld(name);
        WorldMock spyWorld = Mockito.spy(world);

        // getBlockAt(Location) -> ensure chunk loaded
        Mockito.doAnswer(inv -> {
            Location loc = inv.getArgument(0);
            if (loc != null && loc.getWorld() != null) {
                int cx = loc.getBlockX() >> 4;
                int cz = loc.getBlockZ() >> 4;
                spyWorld.loadChunk(cx, cz);
            }
            return inv.callRealMethod();
        }).when(spyWorld).getBlockAt(Mockito.any(Location.class));

        // getBlockAt(int, int, int) -> ensure chunk loaded
        Mockito.doAnswer(inv -> {
            int x = inv.getArgument(0);
            int z = inv.getArgument(2);
            int cx = x >> 4;
            int cz = z >> 4;
            spyWorld.loadChunk(cx, cz);
            return inv.callRealMethod();
        }).when(spyWorld).getBlockAt(Mockito.anyInt(), Mockito.anyInt(), Mockito.anyInt());

        // getChunkAt(Location)
        Mockito.doAnswer(inv -> {
            Location loc = inv.getArgument(0);
            if (loc != null && loc.getWorld() != null) {
                int cx = loc.getBlockX() >> 4;
                int cz = loc.getBlockZ() >> 4;
                spyWorld.loadChunk(cx, cz);
            }
            return inv.callRealMethod();
        }).when(spyWorld).getChunkAt(Mockito.any(Location.class));

        // getChunkAt(int, int)
        Mockito.doAnswer(inv -> {
            int cx = inv.getArgument(0);
            int cz = inv.getArgument(1);
            spyWorld.loadChunk(cx, cz);
            return inv.callRealMethod();
        }).when(spyWorld).getChunkAt(Mockito.anyInt(), Mockito.anyInt());

        return spyWorld;
    }
}



