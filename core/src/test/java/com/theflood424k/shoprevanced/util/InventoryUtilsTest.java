package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression coverage for D13: shop item matching must ignore
 * {@code minecraft:tooltip_display} drift (in particular its
 * {@code hidden_components} list) while still requiring every other
 * component to match exactly.
 */
class InventoryUtilsTest extends BaseMockBukkitTest {

    private static ItemStack tooltipItem(Material material, Set<DataComponentType> hidden) {
        ItemStack item = new ItemStack(material);
        TooltipDisplay display = TooltipDisplay.tooltipDisplay()
                .hiddenComponents(hidden)
                .build();
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, display);
        return item;
    }

    @Test
    void itemsDifferingOnlyInTooltipDisplayMatch() {
        // Simulates a shop-stored key (25-entry hidden list incl. can_place_on,
        // stored_enchantments, no jukebox_playable) vs a freshly given key
        // (24-entry hidden list incl. jukebox_playable, no can_place_on).
        ItemStack stored = tooltipItem(Material.TRIAL_KEY,
                Set.of(DataComponentTypes.CAN_PLACE_ON, DataComponentTypes.STORED_ENCHANTMENTS));
        ItemStack fresh = tooltipItem(Material.TRIAL_KEY,
                Set.of(DataComponentTypes.JUKEBOX_PLAYABLE));

        assertTrue(InventoryUtils.itemstacksAreSimilar(stored, fresh),
                "items differing only in tooltip_display.hidden_components should match");
    }

    @Test
    void itemsDifferingInLoreDoNotMatch() {
        ItemStack a = new ItemStack(Material.TRIAL_KEY);
        ItemMeta ma = a.getItemMeta();
        ma.lore(List.of(Component.text("CAN BE REDEEMED AT SPAWN")));
        a.setItemMeta(ma);

        ItemStack b = new ItemStack(Material.TRIAL_KEY);
        ItemMeta mb = b.getItemMeta();
        mb.lore(List.of(Component.text("Different lore")));
        b.setItemMeta(mb);

        assertFalse(InventoryUtils.itemstacksAreSimilar(a, b),
                "items differing in lore must not match");
    }

    @Test
    void itemsDifferingInCustomDataDoNotMatch() {
        // custom_data is not a DataComponentType in this API version; custom_name
        // is used as the representative non-tooltip data component that must still
        // match exactly (same requirement: any component other than tooltip_display
        // differing must break the match).
        ItemStack a = new ItemStack(Material.TRIAL_KEY);
        ItemMeta ma = a.getItemMeta();
        ma.displayName(Component.text("Vote Key"));
        a.setItemMeta(ma);

        ItemStack b = new ItemStack(Material.TRIAL_KEY);
        ItemMeta mb = b.getItemMeta();
        mb.displayName(Component.text("Other Key"));
        b.setItemMeta(mb);

        assertFalse(InventoryUtils.itemstacksAreSimilar(a, b),
                "items differing in a non-tooltip component must not match");
    }
}
