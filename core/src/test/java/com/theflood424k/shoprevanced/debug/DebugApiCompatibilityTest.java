package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression coverage for the deprecated public debug getters that the ShopRevanced-Debug
 * module split removed.
 *
 * <p>External integrations may still compile against the pre-split API, so the
 * deprecated getters on {@code ShopRevanced} and {@code ConfigManager} must keep
 * resolving through {@link DebugBridge} instead of returning hard-coded defaults.</p>
 */
@Tag("integration")
@Isolated
@SuppressWarnings("deprecation")
class DebugApiCompatibilityTest extends BaseMockBukkitTest {

    private DebugSettings previousSettings;

    @BeforeEach
    void captureSettings() {
        previousSettings = DebugBridge.get();
    }

    @AfterEach
    void restoreSettings() {
        DebugBridge.setSettings(previousSettings);
    }

    @Test
    void pluginDebugGettersDelegateToDebugBridge() {
        DebugBridge.setSettings(new StubDebugSettings());

        assertTrue(getPlugin().getDebug_allowUseOwnShop());
        assertTrue(getPlugin().getDebug_transactionDebugLogs());
        assertEquals(StubDebugSettings.SHOP_CREATE_COOLDOWN, getPlugin().getDebug_shopCreateCooldown());
        assertTrue(getPlugin().getDebug_forceResaveAll());
    }

    @Test
    void configManagerDebugGettersDelegateToDebugBridge() {
        DebugBridge.setSettings(new StubDebugSettings());

        var configManager = getPlugin().getConfigManager();
        assertTrue(configManager.getDebug_allowUseOwnShop());
        assertTrue(configManager.getDebug_transactionDebugLogs());
        assertEquals(StubDebugSettings.SHOP_CREATE_COOLDOWN, configManager.getDebug_shopCreateCooldown());
        assertTrue(configManager.getDebug_forceResaveAll());
    }

    @Test
    void productionDefaultsDisableTransactionDebugLogs() {
        DebugBridge.setSettings(ProductionDebugSettings.INSTANCE);

        assertFalse(ProductionDebugSettings.INSTANCE.transactionDebugLogs());
        assertFalse(getPlugin().getDebug_transactionDebugLogs());
    }

    /** Debug settings with values that differ from every production default. */
    private static final class StubDebugSettings implements DebugSettings {

        private static final int SHOP_CREATE_COOLDOWN = 1234;

        @Override
        public boolean allowUseOwnShop() {
            return true;
        }

        @Override
        public int shopCreateCooldown() {
            return SHOP_CREATE_COOLDOWN;
        }

        @Override
        public boolean forceResaveAll() {
            return true;
        }

        @Override
        public boolean transactionDebugLogs() {
            return true;
        }

        @Override
        public TransactionDiagnostics transactionDiagnostics() {
            return TransactionDiagnostics.NOOP;
        }
    }
}
