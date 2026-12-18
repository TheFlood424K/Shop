package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.util.TransactionError;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.logging.Logger;

/**
 * Debug-distribution implementation of {@link DebugSettings}.
 *
 * <p>This class is compiled only into the ShopRevanced-Debug jar. {@link DebugBridge} detects
 * it reflectively at plugin startup; production distributions never contain it, so all
 * developer tooling silently falls back to {@link ProductionDebugSettings}.</p>
 *
 * <p>Transaction diagnostics reproduce the legacy console output of the pre-split
 * transaction debug logs, gated on the {@code debug.transactionDebugLogs} config value.</p>
 */
public final class ShopDebugSettings implements DebugSettings, TransactionDiagnostics {

    /** Matches the config.yml {@code debug.shopCreateCooldown} default. */
    public static final int DEFAULT_SHOP_CREATE_COOLDOWN = 5000;

    private final boolean allowUseOwnShop;
    private final boolean transactionDebugLogs;
    private final int shopCreateCooldown;
    private final boolean forceResaveAll;
    private final Logger logger;

    /**
     * Creates debug settings from the running plugin's loaded configuration.
     *
     * @param plugin the running plugin instance
     */
    public ShopDebugSettings(ShopRevanced plugin) {
        this(plugin.getConfigManager().getConfig(), plugin.getLogger());
    }

    private ShopDebugSettings(YamlConfiguration config, Logger logger) {
        this.allowUseOwnShop = config.getBoolean("debug.allowUseOwnShop", false);
        this.transactionDebugLogs = config.getBoolean("debug.transactionDebugLogs", false);
        int cooldown = config.getInt("debug.shopCreateCooldown", DEFAULT_SHOP_CREATE_COOLDOWN);
        this.shopCreateCooldown = Math.max(0, cooldown);
        this.forceResaveAll = config.getBoolean("debug.forceResaveAll", false);
        this.logger = logger;
    }

    /**
     * Builds settings from an explicit configuration; used by tests.
     *
     * @param config configuration holding the {@code debug.*} keys
     * @return settings reflecting the given configuration
     */
    static ShopDebugSettings fromConfig(YamlConfiguration config) {
        return new ShopDebugSettings(config, Logger.getLogger("ShopRevanced-Debug"));
    }

    @Override
    public boolean allowUseOwnShop() {
        return allowUseOwnShop;
    }

    @Override
    public int shopCreateCooldown() {
        return shopCreateCooldown;
    }

    @Override
    public boolean forceResaveAll() {
        return forceResaveAll;
    }

    @Override
    public boolean transactionDebugLogs() {
        return transactionDebugLogs;
    }

    @Override
    public TransactionDiagnostics transactionDiagnostics() {
        return this;
    }

    Logger logger() {
        return logger;
    }

    @Override
    public void onPriceRatios(double pricePerItem, double itemsPerPrice) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("* pricePerItem: " + pricePerItem);
        logger.info("* itemsPerPrice: " + itemsPerPrice);
    }

    @Override
    public void onItemsPreRound(double maxPurchasableQuantity, double itemsPerPrice) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("*-* itemsBeingBought (pre-round): " + (maxPurchasableQuantity * itemsPerPrice));
    }

    @Override
    public void onPurchaseDetails(double pricePerItem, double itemsPerPrice, double maxPurchasableQuantity,
                                  int itemsBeingBought, double priceBeingPaid, double buyerAvailableFunds,
                                  int sellerInventoryQuantity) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("*-* priceBeingPaid (pre-round): " + (itemsBeingBought * pricePerItem));
        logger.info("* buyerMaxQtyPurchase: " + (buyerAvailableFunds / pricePerItem) / itemsPerPrice);
        logger.info("* sellerInventoryQuantity: " + sellerInventoryQuantity);
        logger.info("* sellerMaxQtySale: " + sellerInventoryQuantity / itemsPerPrice);
        logger.info("* maxPurchasableQuantity: " + maxPurchasableQuantity);
        logger.info("* itemsBeingBought: " + itemsBeingBought);
        logger.info("* priceBeingPaid: " + priceBeingPaid);
    }

    @Override
    public void onPartialSaleRounding(int roundedQuantity, double quantityPerOriginalAmount,
                                      int itemsBeingBought, double priceBeingPaid) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("*** roundedQuantity: " + roundedQuantity);
        logger.info("*** quantityPerOriginalAmount: " + quantityPerOriginalAmount);
        logger.info("*** itemsBeingBought: " + itemsBeingBought);
        logger.info("*** priceBeingPaid: " + priceBeingPaid);
    }

    @Override
    public void onMaxPurchaseLimitExceeded(int itemsBeingBought, int maxPurchaseAmount) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("itemsBeingBought > maxPurchaseAmount: " + itemsBeingBought + " > " + maxPurchaseAmount);
    }

    @Override
    public void onNegotiationComplete(int amountBeingSold, double price,
                                      int originalAmountBeingSold, double originalPrice) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("-* amountBeingSold: " + amountBeingSold);
        logger.info("-* price: " + price);
        logger.info("-* originalAmountBeingSold: " + originalAmountBeingSold);
        logger.info("-* originalPrice: " + originalPrice);
    }

    @Override
    public void onCancelledByPluginHook() {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("!!! CANCELLED because of plugin hooking into ShopRevanced!");
    }

    @Override
    public void onVerified() {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("Transaction Verified Successfully!");
    }

    @Override
    public void onError(TransactionError error) {
        if (!transactionDebugLogs) {
            return;
        }
        logger.info("TX setError: TransactionError." + error.toString().toUpperCase());
    }
}
