package com.theflood424k.shoprevanced.testsupport;

import com.theflood424k.shoprevanced.debug.DebugSettings;
import com.theflood424k.shoprevanced.debug.TransactionDiagnostics;

/**
 * Debug settings used by the MockBukkit test suite: disables all developer debug
 * tooling while allowing the anti-spam shop creation cooldown to be tuned per test.
 */
public final class TestDebugSettings implements DebugSettings {

    private final int shopCreateCooldown;

    /**
     * Creates test debug settings.
     *
     * @param shopCreateCooldown cooldown in milliseconds between shop creation processes
     */
    public TestDebugSettings(int shopCreateCooldown) {
        this.shopCreateCooldown = shopCreateCooldown;
    }

    @Override
    public boolean allowUseOwnShop() {
        return false;
    }

    @Override
    public int shopCreateCooldown() {
        return shopCreateCooldown;
    }

    @Override
    public boolean forceResaveAll() {
        return false;
    }

    @Override
    public TransactionDiagnostics transactionDiagnostics() {
        return TransactionDiagnostics.NOOP;
    }
}
