package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    // ---------- D15: enchantment capture-drift diagnostics / regressions ----------

    /** VoteKey-like item: identical custom_name + lore on every variant. */
    private static ItemStack voteKey() {
        ItemStack item = new ItemStack(Material.TRIAL_KEY);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Vote Key"));
        meta.lore(List.of(Component.text("CAN BE REDEEMED AT SPAWN")));
        item.setItemMeta(meta);
        return item;
    }

    @Test
    void enchantmentsSplitAcrossEnchantmentsAndStoredEnchantmentsMatch() {
        // stored-style VoteKey: Unbreaking 1 carried under STORED_ENCHANTMENTS
        ItemStack stored = voteKey();
        stored.setData(DataComponentTypes.STORED_ENCHANTMENTS,
                ItemEnchantments.itemEnchantments(Map.of(Enchantment.UNBREAKING, 1)));

        // live-style VoteKey: Unbreaking 1 carried under ENCHANTMENTS
        ItemStack live = voteKey();
        live.setData(DataComponentTypes.ENCHANTMENTS,
                ItemEnchantments.itemEnchantments(Map.of(Enchantment.UNBREAKING, 1)));

        assertTrue(InventoryUtils.itemstacksAreSimilar(stored, live),
                "identical enchantments split across ENCHANTMENTS / STORED_ENCHANTMENTS should match");
    }

    @Test
    void genuinelyDifferentEnchantmentsDoNotMatch() {
        ItemStack stored = voteKey();
        stored.setData(DataComponentTypes.STORED_ENCHANTMENTS,
                ItemEnchantments.itemEnchantments(Map.of(Enchantment.UNBREAKING, 1)));

        ItemStack live = voteKey();
        live.setData(DataComponentTypes.ENCHANTMENTS,
                ItemEnchantments.itemEnchantments(Map.of(Enchantment.UNBREAKING, 2)));

        assertFalse(InventoryUtils.itemstacksAreSimilar(stored, live),
                "different enchantment levels must not match");
    }

    @Test
    void enchantmentsVersusNoEnchantmentsDoNotMatch() {
        ItemStack stored = voteKey();
        stored.setData(DataComponentTypes.STORED_ENCHANTMENTS,
                ItemEnchantments.itemEnchantments(Map.of(Enchantment.UNBREAKING, 1)));

        ItemStack plain = voteKey();

        assertFalse(InventoryUtils.itemstacksAreSimilar(stored, plain),
                "an enchanted item must not match an unenchanted one");
    }

    // ---------- D16: item-name / lore component-structure drift ----------

    /**
     * Stored-form VoteKey: name and lore carried as an empty-text root component
     * with the visible text in `extra` children (as produced by older capture
     * generations), short tooltip_display list.
     */
    private static ItemStack storedVoteKey() {
        ItemStack item = new ItemStack(Material.TRIAL_KEY);
        item.setData(DataComponentTypes.CUSTOM_NAME,
                Component.text("").append(Component.text("Vote Key")));
        item.setData(DataComponentTypes.LORE,
                ItemLore.lore(List.of(
                        Component.text("").append(Component.text("CAN BE REDEEMED AT SPAWN")))));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay()
                        .hiddenComponents(Set.of(DataComponentTypes.CAN_PLACE_ON))
                        .build());
        return item;
    }

    /**
     * Live-form VoteKey: name and lore carried as plain text components,
     * long tooltip_display list.
     */
    private static ItemStack liveVoteKey() {
        ItemStack item = new ItemStack(Material.TRIAL_KEY);
        item.setData(DataComponentTypes.CUSTOM_NAME, Component.text("Vote Key"));
        item.setData(DataComponentTypes.LORE,
                ItemLore.lore(List.of(Component.text("CAN BE REDEEMED AT SPAWN"))));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay()
                        .hiddenComponents(Set.of(DataComponentTypes.JUKEBOX_PLAYABLE))
                        .build());
        return item;
    }

    @Test
    void storedFormAndLiveFormVoteKeysMatch() {
        // Same visible name ("Vote Key") and lore ("CAN BE REDEEMED AT SPAWN"),
        // different component structure and different tooltip_display → match.
        assertTrue(InventoryUtils.itemstacksAreSimilar(storedVoteKey(), liveVoteKey()),
                "stored-form and live-form VoteKeys with the same visible name/lore should match");
    }

    @Test
    void differentLoreTextDoesNotMatch() {
        ItemStack stored = storedVoteKey();
        ItemStack live = liveVoteKey();
        live.setData(DataComponentTypes.LORE,
                ItemLore.lore(List.of(Component.text("Different lore text"))));

        assertFalse(InventoryUtils.itemstacksAreSimilar(stored, live),
                "items differing in lore visible text must not match");
    }

    @Test
    void differentCustomDataDoesNotMatch() {
        ItemStack a = storedVoteKey();
        ItemStack b = liveVoteKey();
        ItemMeta ma = a.getItemMeta();
        ma.getPersistentDataContainer()
                .set(NamespacedKey.minecraft("shoprevanced_test"), PersistentDataType.STRING, "a");
        a.setItemMeta(ma);
        ItemMeta mb = b.getItemMeta();
        mb.getPersistentDataContainer()
                .set(NamespacedKey.minecraft("shoprevanced_test"), PersistentDataType.STRING, "b");
        b.setItemMeta(mb);

        assertFalse(InventoryUtils.itemstacksAreSimilar(a, b),
                "items differing in custom_data must not match");
    }

    @Test
    void nameUnderItemNameVersusCustomNameSameVisibleTextMatches() {
        ItemStack customNameSide = liveVoteKey(); // name under CUSTOM_NAME
        ItemStack itemNameSide = new ItemStack(Material.TRIAL_KEY);
        itemNameSide.setData(DataComponentTypes.ITEM_NAME, Component.text("Vote Key"));
        itemNameSide.setData(DataComponentTypes.LORE,
                ItemLore.lore(List.of(Component.text("CAN BE REDEEMED AT SPAWN"))));
        itemNameSide.setData(DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay()
                        .hiddenComponents(Set.of(DataComponentTypes.JUKEBOX_PLAYABLE))
                        .build());

        assertTrue(InventoryUtils.itemstacksAreSimilar(customNameSide, itemNameSide),
                "name under ITEM_NAME vs CUSTOM_NAME with the same visible text should match");
    }
}

