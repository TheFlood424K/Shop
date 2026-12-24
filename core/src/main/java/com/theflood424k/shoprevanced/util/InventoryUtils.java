package com.theflood424k.shoprevanced.util;


import com.theflood424k.shoprevanced.ShopRevanced;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Repairable;

import java.util.*;

public class InventoryUtils {

    //removes itemstack from inventory
    //returns the amount of items it could not remove
    public static int removeItem(Inventory inventory, ItemStack itemStack) {
        if(inventory == null || itemStack == null || itemStack.getAmount() >= (27 * 64)) // 27 stacks max, large values > 27 stacks can crash server!
            return itemStack == null ? 0 : itemStack.getAmount();
        if (itemStack.getAmount() <= 0)
            return 0;

        ItemStack[] contents = inventory.getContents();
        int amount = itemStack.getAmount();
        for (int i = 0; i < contents.length; i++) {
            ItemStack is = contents[i];
            if (is != null && itemstacksAreSimilar(is, itemStack)) {
                // Take items from stack
                if (is.getAmount() > amount) {
                    contents[i].setAmount(is.getAmount() - amount);
                    amount = 0;
                }
                // If we are equal, remove the stack from the inventory
                else if (is.getAmount() == amount) {
                    contents[i].setType(Material.AIR);
                    amount = 0;
                }
                // We have less than enough, take the amount
                else {
                    amount -= is.getAmount();
                    contents[i].setType(Material.AIR);
                }
                if (amount == 0)
                    break;
            }
        }
        inventory.setContents(contents);
        return amount;
    }

    //takes an ItemStack and splits it up into multiple ItemStacks with correct stack sizes
    //then adds those items to the given inventory
    public static int addItem(Inventory inventory, ItemStack itemStack) {
        if(inventory == null || itemStack == null || itemStack.getAmount() >= (27 * 64)) // 27 stacks max, large values > 27 stacks can crash server!
            return itemStack == null ? 0 : itemStack.getAmount();
        if (itemStack.getAmount() <= 0)
            return 0;
        ArrayList<ItemStack> itemStacksAdding = new ArrayList<ItemStack>();

        //break up the itemstack into multiple ItemStacks with correct stack size
        int fullStacks = itemStack.getAmount() / itemStack.getMaxStackSize();
        int partialStack = itemStack.getAmount() % itemStack.getMaxStackSize();
        for (int i = 0; i < fullStacks; i++) {
            ItemStack is = itemStack.clone();
            is.setAmount(is.getMaxStackSize());
            itemStacksAdding.add(is);
        }
        ItemStack is = itemStack.clone();
        is.setAmount(partialStack);
        if (partialStack > 0)
            itemStacksAdding.add(is);

        //try adding all items from itemStacksAdding and return number of ones you couldnt add
        int amount = 0;
        HashMap<Integer, ItemStack> noAdd = inventory.addItem(itemStacksAdding.toArray(new ItemStack[0]));
        for (ItemStack noAddItemstack : noAdd.values()) {
            amount += noAddItemstack.getAmount();
        }
        return amount;
    }

    public static boolean hasRoom(Inventory inventory, ItemStack itemStack) {
        if (inventory == null || itemStack == null || itemStack.getAmount() >= (27 * 64)) // 27 stacks max, large values > 27 stacks can crash server!
            return false;
        if (itemStack.getAmount() <= 0)
            return true;

        // Check a cloned inventory instead of modifying the existing inventory
        Inventory clonedInv = getVirtualInventory(inventory);

        // Check if we can successfully add all the items to the players inventory
        int itemsLeftToAdd = addItem(clonedInv, itemStack);
        if (itemsLeftToAdd > 0) {
            return false;
        }
        return true;
    }

    public static Inventory getVirtualInventory(Inventory inventory) {
        // Check a cloned inventory instead of manipulating the original inventory
        Inventory clonedInv = Bukkit.createInventory(null, inventory.getStorageContents().length);
        clonedInv.setContents(inventory.getStorageContents());

        return clonedInv;
    }

    //gets the amount of items in inventory
    public static int getAmount(Inventory inventory, ItemStack itemStack){
        if(inventory == null)
            return 0;
        ItemStack[] contents = inventory.getStorageContents();
        int amount = 0;
        for (int i = 0; i < contents.length; i++) {
            ItemStack is = contents[i];
            if (is != null) {
                if (itemstacksAreSimilar(itemStack, is)) {
                    amount += is.getAmount();
                }
            }
        }
        return amount;
    }

    public static boolean itemstacksAreSimilar(ItemStack i1, ItemStack i2){
        if(i1 == null || i2 == null)
            return false;
        if(i1.getType() != i2.getType())
            return false;

        ItemStack itemStack1 = i1.clone();
        ItemStack itemStack2 = i2.clone();

        ItemMeta meta1 = itemStack1.getItemMeta();
        ItemMeta meta2 = itemStack2.getItemMeta();
        if (!ShopRevanced.getPlugin().checkItemDurability()) {
            if (meta1 instanceof Damageable) ((Damageable) meta1).setDamage(0);
            if (meta2 instanceof Damageable) ((Damageable) meta2).setDamage(0);
            if (meta1 != null) itemStack1.setItemMeta(meta1);
            if (meta2 != null) itemStack2.setItemMeta(meta2);
        }
        if (ShopRevanced.getPlugin().ignoreItemRepairCost()) {
            if (meta1 instanceof Repairable) ((Repairable) meta1).setRepairCost(0);
            if (meta2 instanceof Repairable) ((Repairable) meta2).setRepairCost(0);
            if (meta1 != null) itemStack1.setItemMeta(meta1);
            if (meta2 != null) itemStack2.setItemMeta(meta2);
        }

        ItemMeta i1Meta = itemStack1.getItemMeta();
        ItemMeta i2Meta = itemStack2.getItemMeta();


        // Check if shulker box contents are identical
        if(itemStack1.getType().toString().toLowerCase().contains("shulker_box")){
            if (!itemStack2.getType().toString().toLowerCase().contains("shulker_box")) return false;

            // Note: You must reference i1 and i2 here, if you do not then both inventories are identical for some reason... Do not reference the cloned item stacks here...
            ItemMeta bsm1Meta = i1.getItemMeta();
            ItemMeta bsm2Meta = i2.getItemMeta();
            if (!(bsm1Meta instanceof BlockStateMeta) || !(bsm2Meta instanceof BlockStateMeta)) return false;
            BlockStateMeta bsm1 = (BlockStateMeta) bsm1Meta;
            BlockStateMeta bsm2 = (BlockStateMeta) bsm2Meta;
            Inventory inv1 = ((ShulkerBox) bsm1.getBlockState()).getInventory();
            Inventory inv2 = ((ShulkerBox) bsm2.getBlockState()).getInventory();

            ItemStack[] inv1Contents = inv1.getContents();
            ItemStack[] inv2Contents = inv2.getContents();

            for (int i = 0; i < inv1Contents.length; i++) {
                ItemStack inv1Item = inv1Contents[i];
                ItemStack inv2Item = inv2Contents[i];

                if (inv1Item == null && inv2Item == null) continue;
                if (inv1Item == null && inv2Item != null) return false;
                if (inv1Item != null && inv2Item == null) return false;
                if (!itemstacksAreSimilar(inv1Item, inv2Item)) return false;
            }
        }


        //fix NBT attributes for cached older items to be compatible with Spigot serializer updates
        if (i1Meta != null && i2Meta != null && i1Meta.hasAttributeModifiers() && i2Meta.hasAttributeModifiers()) {
            i1Meta.setAttributeModifiers(i1Meta.getAttributeModifiers());
            i2Meta.setAttributeModifiers(i2Meta.getAttributeModifiers());
            itemStack1.setItemMeta(i1Meta);
            itemStack2.setItemMeta(i2Meta);
        }

        // Normalize enchantment capture drift: the same enchantments may be stored
        // under DataComponentTypes.ENCHANTMENTS (directly enchanted) or under
        // DataComponentTypes.STORED_ENCHANTMENTS (anvil/applied, older component
        // defaults) depending on how the item was obtained. If both sides carry the
        // same enchantment map, strip both components so isSimilar() compares the
        // rest; if the maps differ, or only one side is enchanted, the items do
        // not match. Lore, custom name, custom data and every other component stay
        // strict.
        //
        // Read from the originals (i1/i2), not the clones: some server
        // implementations' ItemStack.clone() does not preserve data components, and
        // the clones are only used for the final isSimilar() comparison.
        Map<Enchantment, Integer> enchantments1 = enchantments(i1);
        Map<Enchantment, Integer> enchantments2 = enchantments(i2);
        boolean hasEnchantments1 = i1.getData(DataComponentTypes.ENCHANTMENTS) != null
                || i1.getData(DataComponentTypes.STORED_ENCHANTMENTS) != null;
        boolean hasEnchantments2 = i2.getData(DataComponentTypes.ENCHANTMENTS) != null
                || i2.getData(DataComponentTypes.STORED_ENCHANTMENTS) != null;

        if (hasEnchantments1 && hasEnchantments2) {
            if (!enchantments1.equals(enchantments2)) {
                return false;
            }
            itemStack1.unsetData(DataComponentTypes.ENCHANTMENTS);
            itemStack1.unsetData(DataComponentTypes.STORED_ENCHANTMENTS);
            itemStack2.unsetData(DataComponentTypes.ENCHANTMENTS);
            itemStack2.unsetData(DataComponentTypes.STORED_ENCHANTMENTS);
        } else if (hasEnchantments1 != hasEnchantments2) {
            return false;
        }

        // Ignore minecraft:tooltip_display drift: items captured under older
        // component defaults carry different hidden_components lists than freshly
        // created items. tooltip_display is purely presentational and must not
        // affect stock counting or trade matching. Strip it from both sides before
        // the final similarity check; every other component must still match exactly.
        itemStack1.unsetData(DataComponentTypes.TOOLTIP_DISPLAY);
        itemStack2.unsetData(DataComponentTypes.TOOLTIP_DISPLAY);

        // Normalize item-name and lore component-structure drift: items captured
        // under older component defaults may carry the visible name/lore as an
        // empty-text root component with the real text in `extra` children, while
        // freshly captured items carry them as plain text components. The raw
        // component structure must not affect matching — only the visible text.
        // custom_data and all other components stay strict.
        if (!nameMatches(i1, i2)) {
            return false;
        }
        if (!loreMatches(i1, i2)) {
            return false;
        }
        itemStack1.unsetData(DataComponentTypes.CUSTOM_NAME);
        itemStack1.unsetData(DataComponentTypes.ITEM_NAME);
        itemStack1.unsetData(DataComponentTypes.LORE);
        itemStack2.unsetData(DataComponentTypes.CUSTOM_NAME);
        itemStack2.unsetData(DataComponentTypes.ITEM_NAME);
        itemStack2.unsetData(DataComponentTypes.LORE);

        return itemStack1.isSimilar(itemStack2);
    }

    /**
     * Returns true when the visible item name of both stacks is equal. The name
     * may be carried under {@link DataComponentTypes#CUSTOM_NAME} or under
     * {@link DataComponentTypes#ITEM_NAME}; a placement difference alone does not
     * fail the match — only a difference in the visible text does. Reads from the
     * originals, since some server implementations' {@code clone()} drops data
     * components.
     */
    private static boolean nameMatches(ItemStack i1, ItemStack i2) {
        return visibleName(i1).equals(visibleName(i2));
    }

    /**
     * Returns true when the visible lore lines of both stacks are equal as a list
     * of plain-text lines. Raw component structure (empty-text wrapper plus extra
     * children versus a plain component) does not matter — only the visible text
     * of each line. Reads from the originals.
     */
    private static boolean loreMatches(ItemStack i1, ItemStack i2) {
        return visibleLoreLines(i1).equals(visibleLoreLines(i2));
    }

    private static String visibleName(ItemStack item) {
        Component customName = item.getData(DataComponentTypes.CUSTOM_NAME);
        Component itemName = item.getData(DataComponentTypes.ITEM_NAME);
        Component name = customName != null ? customName : itemName;
        return name != null ? PlainTextComponentSerializer.plainText().serialize(name) : "";
    }

    private static List<String> visibleLoreLines(ItemStack item) {
        ItemLore lore = item.getData(DataComponentTypes.LORE);
        if (lore == null) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (Component line : lore.lines()) {
            lines.add(PlainTextComponentSerializer.plainText().serialize(line));
        }
        return lines;
    }

    /**
     * Merges the enchantments carried under {@link DataComponentTypes#ENCHANTMENTS}
     * and {@link DataComponentTypes#STORED_ENCHANTMENTS} into a single map, so the
     * two capture styles can be compared regardless of which component holds them.
     */
    private static Map<Enchantment, Integer> enchantments(ItemStack item) {
        Map<Enchantment, Integer> map = new HashMap<>();
        ItemEnchantments current = item.getData(DataComponentTypes.ENCHANTMENTS);
        if (current != null) {
            map.putAll(current.enchantments());
        }
        ItemEnchantments stored = item.getData(DataComponentTypes.STORED_ENCHANTMENTS);
        if (stored != null) {
            map.putAll(stored.enchantments());
        }
        return map;
    }

    public static boolean isEmpty(Inventory inv){
        if(inv == null)
            return true;
        for(ItemStack it : inv.getContents())
        {
            if(it != null)
                return false;
        }
        return true;
    }

    public static ItemStack getRandomItem(Inventory inv){
        if(inv == null)
            return null;
        ArrayList<ItemStack> contents = new ArrayList<>();
        for(ItemStack it : inv.getContents())
        {
            if(it != null){
                contents.add(it);
            }

        }
        if(contents.size() == 0)
            return null;
        Collections.shuffle(contents);

        int index = new Random().nextInt(contents.size());
        return contents.get(index);
    }
}


