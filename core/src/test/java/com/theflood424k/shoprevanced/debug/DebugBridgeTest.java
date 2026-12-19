package com.theflood424k.shoprevanced.debug;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link DebugBridge}: the production settings contract and the settings
 * override hook used by the test suite.
 *
 * <p>{@link DebugBridge} holds global static state, so this class is isolated from the
 * parallel MockBukkit tests, which install {@code TestDebugSettings} at startup. The
 * bridge's default state cannot be asserted here because other test classes may have
 * already installed their own settings; the production defaults are asserted directly
 * against {@link ProductionDebugSettings#INSTANCE} instead.</p>
 */
@Isolated
class DebugBridgeTest {

    @AfterEach
    void restoreProductionDefaults() {
        DebugBridge.setSettings(ProductionDebugSettings.INSTANCE);
    }

    @Test
    void productionSettingsProvideDisabledDefaults() {
        DebugSettings settings = ProductionDebugSettings.INSTANCE;

        assertFalse(settings.allowUseOwnShop());
        assertEquals(ProductionDebugSettings.DEFAULT_SHOP_CREATE_COOLDOWN, settings.shopCreateCooldown());
        assertFalse(settings.forceResaveAll());
        assertFalse(settings.transactionDebugLogs());
        assertSame(TransactionDiagnostics.NOOP, settings.transactionDiagnostics());
    }

    @Test
    void setSettingsOverridesActiveSettings() {
        DebugSettings custom = new DebugSettings() {
            @Override
            public boolean allowUseOwnShop() {
                return true;
            }

            @Override
            public int shopCreateCooldown() {
                return 42;
            }

            @Override
            public boolean forceResaveAll() {
                return false;
            }

            @Override
            public boolean transactionDebugLogs() {
                return true;
            }

            @Override
            public TransactionDiagnostics transactionDiagnostics() {
                return TransactionDiagnostics.NOOP;
            }
        };

        DebugBridge.setSettings(custom);

        assertSame(custom, DebugBridge.get());
        assertTrue(DebugBridge.get().allowUseOwnShop());
        assertEquals(42, DebugBridge.get().shopCreateCooldown());
        assertTrue(DebugBridge.get().transactionDebugLogs());
    }
}
