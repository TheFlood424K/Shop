package com.theflood424k.shoprevanced;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.CurrencyType;
import com.theflood424k.shoprevanced.util.ItemNameUtil;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression test for D8: after {@link ShopRevanced#setItemCurrency(ItemStack)} and a {@link ShopRevanced#reload()},
 * the currency display name used by signs/messages ({@link ShopRevanced#getCurrencyName()} and
 * {@link ShopRevanced#getPriceString(double, boolean)}) must reflect the item actually charged in trades,
 * not the stale {@code currency.name} from config.yml.
 */
public class ShopRevancedCurrencyNameReloadTest extends BaseMockBukkitTest {

    private static String plainName(ItemStack item) {
        return PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(item));
    }

    @Test
    void currencyNameDerivesFromItemCurrencyNotConfig() {
        ShopRevanced plugin = getPlugin();
        assertEquals(CurrencyType.ITEM, plugin.getCurrencyType());
        assertEquals(plainName(plugin.getItemCurrency()), plugin.getCurrencyName(),
                "getCurrencyName() must name the charged item, not config currency.name");
    }

    @Test
    void setCurrencyToGoldThenReloadShowsGold() {
        ShopRevanced plugin = getPlugin();

        ItemStack emerald = new ItemStack(Material.EMERALD);
        ItemStack gold = new ItemStack(Material.GOLD_INGOT);
        String emeraldName = plainName(emerald);
        String goldName = plainName(gold);

        // Baseline: emerald
        plugin.setItemCurrency(emerald);
        plugin.reload();
        assertEquals(emeraldName, plugin.getCurrencyName());
        assertNotEquals("Emerald(s)", plugin.getCurrencyName());

        // Switch to gold + reload: signs/messages must now say the gold item's name
        plugin.setItemCurrency(gold);
        plugin.reload();
        assertEquals(goldName, plugin.getCurrencyName(),
                "After setcurrency to gold + reload, currency name must be the gold item name");
        assertNotEquals(emeraldName, plugin.getCurrencyName());
        assertNotEquals("Emerald(s)", plugin.getCurrencyName(),
                "config currency.name must not leak into the display after a currency switch");

        // Price formatting used by signs/messages must use the new name too
        assertTrue(plugin.getPriceString(10, false).contains(goldName),
                "getPriceString must render the gold currency name");
    }

    @Test
    void setCurrencyBackToEmeraldThenReloadShowsEmerald() {
        ShopRevanced plugin = getPlugin();

        ItemStack emerald = new ItemStack(Material.EMERALD);
        ItemStack gold = new ItemStack(Material.GOLD_INGOT);
        String emeraldName = plainName(emerald);
        String goldName = plainName(gold);

        // Switch to gold then back to emerald, with a reload after each
        plugin.setItemCurrency(gold);
        plugin.reload();
        assertEquals(goldName, plugin.getCurrencyName());

        plugin.setItemCurrency(emerald);
        plugin.reload();
        assertEquals(emeraldName, plugin.getCurrencyName(),
                "After setcurrency back to emerald + reload, currency name must be emerald again");
        assertNotEquals(goldName, plugin.getCurrencyName());
        assertTrue(plugin.getPriceString(7, false).contains(emeraldName),
                "getPriceString must render the emerald currency name again");
    }
}
