package com.theflood424k.shoprevanced;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Tests for Spigot-to-Paper migration compatibility changes:
 * VaultUnlocked economy integration, GriefPrevention3D hook, and GeyserMC/Floodgate compatibility.
 * <p>
 * VaultUnlocked 2.x registers its Bukkit plugin as {@code Vault}; older installations may use
 * {@code VaultUnlocked}. Both names are exercised with a registered economy service.
 */
class ShopCompatibilityTest extends BaseMockBukkitTest {

    // ---------- VaultUnlocked / Economy ----------

    @Test
    void setupEconomy_noVaultUnlockedPlugin_returnsFalse() throws Exception {
        // VaultUnlocked is not installed in the MockBukkit test environment,
        // so getPlugin("VaultUnlocked") returns null and setupEconomy returns false.
        Method setupEconomy = ShopRevanced.class.getDeclaredMethod("setupEconomy");
        setupEconomy.setAccessible(true);
        boolean result = (boolean) setupEconomy.invoke(getPlugin());

        assertFalse(result, "setupEconomy should return false when VaultUnlocked is not installed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Vault", "VaultUnlocked"})
    void setupEconomy_supportedRuntimeNameAndProvider_returnsTrue(String runtimeName) {
        PluginMock vault = MockBukkit.createMockPlugin(runtimeName);
        Economy economy = Mockito.mock(Economy.class);
        getServer().getServicesManager().register(Economy.class, economy, vault, ServicePriority.Normal);

        assertTrue(getPlugin().getConfigManager().setupEconomy());
        assertSame(economy, getPlugin().getConfigManager().getEconomy());
    }

    @Test
    void economy_injected_viaEconField_getEconomyReturnsIt() throws Exception {
        // Simulates what setupEconomy() does on success: sets the econ field from the Economy service.
        Economy mockedEconomy = Mockito.mock(Economy.class);
        setPluginField("econ", mockedEconomy);

        assertSame(mockedEconomy, getPlugin().getEconomy(),
                "getEconomy() should return the economy instance set by setupEconomy");
    }

    // ---------- GriefPrevention3D ----------

    @Test
    void griefPreventionIntegrationEnabled_defaultsToTrue() throws Exception {
        boolean enabled = getPluginField("griefPreventionIntegrationEnabled");
        assertTrue(enabled, "griefPreventionIntegrationEnabled should default to true");
    }

    @Test
    void isGriefPreventionIntegrationEnabled_getterReturnsFieldValue() throws Exception {
        setPluginField("griefPreventionIntegrationEnabled", false);
        assertFalse(getPlugin().isGriefPreventionIntegrationEnabled(),
                "isGriefPreventionIntegrationEnabled() should return false when field is false");

        setPluginField("griefPreventionIntegrationEnabled", true);
        assertTrue(getPlugin().isGriefPreventionIntegrationEnabled(),
                "isGriefPreventionIntegrationEnabled() should return true when field is true");
    }

    // ---------- GeyserMC / Floodgate ----------

    @Test
    void geyserIntegrationEnabled_defaultsToTrue() throws Exception {
        boolean enabled = getPluginField("geyserIntegrationEnabled");
        assertTrue(enabled, "geyserIntegrationEnabled should default to true");
    }

    @Test
    void isGeyserIntegrationEnabled_getterReturnsFieldValue() throws Exception {
        setPluginField("geyserIntegrationEnabled", false);
        assertFalse(getPlugin().isGeyserIntegrationEnabled(),
                "isGeyserIntegrationEnabled() should return false when field is false");

        setPluginField("geyserIntegrationEnabled", true);
        assertTrue(getPlugin().isGeyserIntegrationEnabled(),
                "isGeyserIntegrationEnabled() should return true when field is true");
    }
}


