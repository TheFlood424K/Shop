package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ItemHoverEventHelperTest extends BaseMockBukkitTest {

    @Test
    void bulkStackUsesSingleItemPreviewWithoutChangingSourceAmount() {
        ItemStack bulkStack = new ItemStack(Material.DIAMOND, 1000);

        ItemStack preview = ItemHoverEventHelper.singleItemPreview(bulkStack);

        assertNotNull(preview);
        assertEquals(1, preview.getAmount());
        assertEquals(1000, bulkStack.getAmount());
    }
}
