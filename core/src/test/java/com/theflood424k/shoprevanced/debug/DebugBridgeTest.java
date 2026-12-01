package com.theflood424k.shoprevanced.debug;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link DebugBridge}: production defaults and the settings override hook
 * used by the test suite.
 *
 * <p>{@link DebugBridge} holds global static state, so this class is isolated from the
 * parallel MockBukkit tests, which install {@code TestDebugSettings} at startup.</p>
 */
@Isolated
class DebugBridgeTest {

    @AfterEach
    void restoreProductionDefaults() {
        DebugBridge.setSettings(ProductionDebugSettings.INSTANCE);
    }

    @Test
    void bridgeDefaultsToProductionSettings() {
        DebugSettings settings = DebugBridge.get();

        assertTrue(settings instanceof ProductionDebugSettings,
                "expected production defaults, got: " + settings.getClass().getName());
        assertFalse(settings.allowUseOwnShop());
        assertEquals(ProductionDebugSettings.DEFAULT_SHOP_CREATE_COOLDOWN, settings.shopCreateCooldown());
        assertFalse(settings.forceResaveAll());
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
            public TransactionDiagnostics transactionDiagnostics() {
                return TransactionDiagnostics.NOOP;
            }
        };

        DebugBridge.setSettings(custom);

        assertSame(custom, DebugBridge.get());
        assertTrue(DebugBridge.get().allowUseOwnShop());
        assertEquals(42, DebugBridge.get().shopCreateCooldown());
    }
}
