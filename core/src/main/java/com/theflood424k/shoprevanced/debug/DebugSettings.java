package com.theflood424k.shoprevanced.debug;

/**
 * Developer debug tooling seam.
 *
 * <p>Production builds resolve to {@link ProductionDebugSettings}: debug behavior is
 * disabled and transaction diagnostics are discarded. The ShopRevanced-Debug distribution adds
 * a module whose implementation reads the {@code debug.*} section of config.yml and is
 * loaded reflectively by {@link DebugBridge}, so no debug tooling is compiled into the
 * production jar.</p>
 */
public interface DebugSettings {

    /** Allows players to buy from and sell to their own shops (developer testing bypass). */
    boolean allowUseOwnShop();

    /** Cooldown in milliseconds between starting new shop creation processes. */
    int shopCreateCooldown();

    /** Forces every shop to be saved right after loading (NBT migration tool). */
    boolean forceResaveAll();

    /**
     * Whether verbose transaction diagnostics should be printed to the console.
     * Production builds always disable this.
     *
     * @return {@code true} when transaction debug logging is enabled
     */
    default boolean transactionDebugLogs() {
        return false;
    }

    /** Returns the transaction diagnostics sink; production builds return a no-op sink. */
    TransactionDiagnostics transactionDiagnostics();
}
