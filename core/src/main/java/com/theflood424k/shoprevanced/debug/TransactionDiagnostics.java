package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.util.TransactionError;

/**
 * Diagnostic events emitted while a transaction is negotiated and verified.
 *
 * <p>Core code only forwards raw values; all formatting lives in the ShopRevanced-Debug
 * distribution. Every method is a no-op by default so production builds (which ship
 * no debug tooling at all) can share the single empty {@link #NOOP} sink.</p>
 */
public interface TransactionDiagnostics {

    /** Shared no-op sink used by production builds. */
    TransactionDiagnostics NOOP = new TransactionDiagnostics() {};

    /** Emitted with the calculated single-item price ratios. */
    default void onPriceRatios(double pricePerItem, double itemsPerPrice) {}

    /** Emitted with the pre-round item quantity for the purchase. */
    default void onItemsPreRound(double maxPurchasableQuantity, double itemsPerPrice) {}

    /** Emitted with the full purchase calculation details. */
    default void onPurchaseDetails(double pricePerItem, double itemsPerPrice, double maxPurchasableQuantity,
                                   int itemsBeingBought, double priceBeingPaid, double buyerAvailableFunds,
                                   int sellerInventoryQuantity) {}

    /** Emitted when partial sales are disabled and quantities are rounded back to original sale sizes. */
    default void onPartialSaleRounding(int roundedQuantity, double quantityPerOriginalAmount,
                                       int itemsBeingBought, double priceBeingPaid) {}

    /** Emitted when the negotiated quantity is capped by the maximum purchase amount. */
    default void onMaxPurchaseLimitExceeded(int itemsBeingBought, int maxPurchaseAmount) {}

    /** Emitted with the final negotiated values. */
    default void onNegotiationComplete(int amountBeingSold, double price,
                                       int originalAmountBeingSold, double originalPrice) {}

    /** Emitted when another plugin cancels the transaction event. */
    default void onCancelledByPluginHook() {}

    /** Emitted when the transaction passed verification. */
    default void onVerified() {}

    /** Emitted for every transaction verification error state. */
    default void onError(TransactionError error) {}
}
