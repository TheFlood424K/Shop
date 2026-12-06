package com.theflood424k.shoprevanced.debug;

/**
 * Production defaults for {@link DebugSettings}: all developer debug tools are disabled.
 *
 * <p>The ShopRevanced-Debug distribution replaces this instance through
 * {@link DebugBridge#initialize}; the production jar only ever sees these defaults.</p>
 */
public final class ProductionDebugSettings implements DebugSettings {

    /** Matches the config.yml {@code debug.shopCreateCooldown} default so production keeps the anti-spam cooldown. */
    public static final int DEFAULT_SHOP_CREATE_COOLDOWN = 5000;

    static final ProductionDebugSettings INSTANCE = new ProductionDebugSettings();

    private ProductionDebugSettings() {}

    @Override
    public boolean allowUseOwnShop() {
        return false;
    }

    @Override
    public int shopCreateCooldown() {
        return DEFAULT_SHOP_CREATE_COOLDOWN;
    }

    @Override
    public boolean forceResaveAll() {
        return false;
    }

    @Override
    public boolean transactionDebugLogs() {
        return false;
    }

    @Override
    public TransactionDiagnostics transactionDiagnostics() {
        return TransactionDiagnostics.NOOP;
    }
}
