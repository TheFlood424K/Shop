package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.util.TransactionError;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link ShopDebugSettings}: config key mapping and the legacy transaction
 * diagnostic console output reproduced by the ShopRevanced-Debug distribution.
 *
 * <p>The diagnostics are captured by temporarily replacing the global {@link System#out}
 * stream, so the class is locked on the {@link Resources#SYSTEM_OUT} resource to keep the
 * capture deterministic even if parallel test execution is enabled.</p>
 */
@ResourceLock(Resources.SYSTEM_OUT)
@Isolated
class ShopDebugSettingsTest {

    @Test
    void emptyConfigFallsBackToDefaults() {
        ShopDebugSettings settings = ShopDebugSettings.fromConfig(new YamlConfiguration());

        assertEquals(false, settings.allowUseOwnShop());
        assertEquals(ShopDebugSettings.DEFAULT_SHOP_CREATE_COOLDOWN, settings.shopCreateCooldown());
        assertEquals(false, settings.forceResaveAll());
        assertEquals(false, settings.transactionDebugLogs());
    }

    @Test
    void configKeysAreRead() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("debug.allowUseOwnShop", true);
        config.set("debug.transactionDebugLogs", true);
        config.set("debug.shopCreateCooldown", 250);
        config.set("debug.forceResaveAll", true);

        ShopDebugSettings settings = ShopDebugSettings.fromConfig(config);

        assertEquals(true, settings.allowUseOwnShop());
        assertEquals(250, settings.shopCreateCooldown());
        assertEquals(true, settings.forceResaveAll());
        assertEquals(true, settings.transactionDebugLogs());
    }

    @Test
    void negativeCooldownIsClampedToZero() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("debug.shopCreateCooldown", -5);

        ShopDebugSettings settings = ShopDebugSettings.fromConfig(config);

        assertEquals(0, settings.shopCreateCooldown());
    }

    @Test
    void transactionDiagnosticsReturnsSelf() {
        ShopDebugSettings settings = ShopDebugSettings.fromConfig(new YamlConfiguration());

        assertSame(settings, settings.transactionDiagnostics());
    }

    @Test
    void diagnosticsAreSilentWhenTransactionDebugLogsDisabled() {
        ShopDebugSettings settings = ShopDebugSettings.fromConfig(new YamlConfiguration());

        String out = captureConsole(settings);

        assertTrue(out.isEmpty(), "expected no diagnostic output when disabled, got: " + out);
    }

    @Test
    void diagnosticsReproduceLegacyPriceRatioLines() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> s.onPriceRatios(1.5, 2.0));

        assertTrue(out.contains("* pricePerItem: 1.5"), out);
        assertTrue(out.contains("* itemsPerPrice: 2.0"), out);
    }

    @Test
    void diagnosticsReproduceLegacyPurchaseDetailLines() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> {
            s.onItemsPreRound(2.0, 16.0);
            s.onPurchaseDetails(2.0, 0.5, 200.0, 100, 200.0, 100.0, 64);
        });

        assertTrue(out.contains("*-* itemsBeingBought (pre-round): 32.0"), out);
        assertTrue(out.contains("*-* priceBeingPaid (pre-round): 200.0"), out);
        assertTrue(out.contains("* buyerMaxQtyPurchase: 100.0"), out);
        assertTrue(out.contains("* sellerInventoryQuantity: 64"), out);
        assertTrue(out.contains("* sellerMaxQtySale: 128.0"), out);
        assertTrue(out.contains("* maxPurchasableQuantity: 200.0"), out);
        assertTrue(out.contains("* itemsBeingBought: 100"), out);
        assertTrue(out.contains("* priceBeingPaid: 200.0"), out);
    }

    @Test
    void diagnosticsReproduceLegacyPartialSaleRoundingLines() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> s.onPartialSaleRounding(4, 0.25, 4, 1.0));

        assertTrue(out.contains("*** roundedQuantity: 4"), out);
        assertTrue(out.contains("*** quantityPerOriginalAmount: 0.25"), out);
        assertTrue(out.contains("*** itemsBeingBought: 4"), out);
        assertTrue(out.contains("*** priceBeingPaid: 1.0"), out);
    }

    @Test
    void diagnosticsReproduceLegacyMaxPurchaseLimitLine() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> s.onMaxPurchaseLimitExceeded(100, 10));

        assertTrue(out.contains("itemsBeingBought > maxPurchaseAmount: 100 > 10"), out);
    }

    @Test
    void diagnosticsReproduceLegacyNegotiationCompleteLines() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> s.onNegotiationComplete(32, 512.0, 64, 1024.0));

        assertTrue(out.contains("-* amountBeingSold: 32"), out);
        assertTrue(out.contains("-* price: 512.0"), out);
        assertTrue(out.contains("-* originalAmountBeingSold: 64"), out);
        assertTrue(out.contains("-* originalPrice: 1024.0"), out);
    }

    @Test
    void diagnosticsReproduceLegacyVerificationAndCancellationLines() {
        ShopDebugSettings settings = enabledSettings();
        String out = captureConsole(settings, s -> {
            s.onCancelledByPluginHook();
            s.onVerified();
            s.onError(TransactionError.INSUFFICIENT_FUNDS_SHOP);
        });

        assertTrue(out.contains("!!! CANCELLED because of plugin hooking into ShopRevanced!"), out);
        assertTrue(out.contains("Transaction Verified Successfully!"), out);
        assertTrue(out.contains("TX setError: TransactionError.INSUFFICIENT_FUNDS_SHOP"), out);
    }

    private static ShopDebugSettings enabledSettings() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("debug.transactionDebugLogs", true);
        return ShopDebugSettings.fromConfig(config);
    }

    private static String captureConsole(ShopDebugSettings settings) {
        return captureConsole(settings, s -> {
            s.onPriceRatios(1.0, 1.0);
            s.onItemsPreRound(1.0, 1.0);
            s.onPurchaseDetails(1.0, 1.0, 1.0, 1, 1.0, 1.0, 1);
            s.onPartialSaleRounding(1, 1.0, 1, 1.0);
            s.onMaxPurchaseLimitExceeded(2, 1);
            s.onNegotiationComplete(1, 1.0, 1, 1.0);
            s.onCancelledByPluginHook();
            s.onVerified();
            s.onError(TransactionError.NONE);
        });
    }

    private static String captureConsole(ShopDebugSettings settings, Consumer<ShopDebugSettings> action) {
        PrintStream original = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream replacement = new PrintStream(captured, true, StandardCharsets.UTF_8);
        System.setOut(replacement);
        try {
            action.accept(settings);
        } finally {
            replacement.flush();
            System.setOut(original);
            replacement.close();
        }
        return captured.toString(StandardCharsets.UTF_8);
    }
}
