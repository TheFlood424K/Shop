package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.testsupport.ShopCreationFlowTestUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;


import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
public class ShopCreationChestTest extends BaseMockBukkitTest {

    @Test
    void createUsingChestFlow_withChatSteps() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();
        // create the ShopRevanced
        AbstractShop shop = createShop(player, world, 10, 65, 10, new ItemStack(Material.DIRT), "sell", 8, "1");
        assertEquals(Material.DIRT, shop.getItemStack().getType());
    }

    AbstractShop createShop(PlayerMock player, World world, int x, int y, int z, ItemStack item, String type, int amount, String price) {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();
        return ShopCreationFlowTestUtil.createShop(server, plugin, player, world, x, y, z, item, type, amount, price);
    }

    @Test
    void cancelCreationByTypingCancelInChat() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();
        player.setOp(true);

        // Enable chest creation
        setConfig("allowCreateMethodChest", true);

        // Place chest with free space to the NORTH for sign placement
        Location chestLoc = new Location(world, 60, 65, 10);
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);
        world.getBlockAt(chestLoc.clone().add(0, 0, -1)).setType(Material.AIR);
        stubCalculateBlockFaceForSign(BlockFace.NORTH);

        // Start creation by sneaking and left-clicking the chest with an item in hand
        player.setSneaking(true);
        ItemStack item = new ItemStack(Material.DIRT);
        player.getInventory().setItemInMainHand(item);
        PlayerInteractEvent startCreate = new PlayerInteractEvent(
                player,
                Action.LEFT_CLICK_BLOCK,
                item,
                chestBlock,
                BlockFace.NORTH,
                EquipmentSlot.HAND
        );
        server.getPluginManager().callEvent(startCreate);

        // Drain initial creation messages
        while (player.nextMessage() != null) {}

        // Type "cancel" in chat to abort the creation process
        sendChatMessage(player, "cancel");

        // Assert: no ShopRevanced was created/registered for chest
        server.getScheduler().performTicks(5);
        server.getScheduler().waitAsyncTasksFinished();
        assertNull(getPlugin().getShopRevancedHandler().getShopByChest(chestBlock), "ShopRevanced should not be created when creation is cancelled");
        assertNull(getPlugin().getMiscListener().getShopRevancedCreationProcess(player), "ShopRevanced creation process should be removed after cancel");
        assertEquals("§cCancelled shop creation.", player.nextMessage(), "Player should be sent cancel message");
    }

    @Test
    void preventCreationOnExistingChest_interactEarlyReturn() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        // Arrange: an existing ShopRevanced on a chest
        AbstractShop existing = ShopCreationFlowTestUtil.createShop(server, getPlugin(), player, world, 50, 65, 10, new ItemStack(Material.DIRT), "sell", 8, "1");
        assertNotNull(existing);

        // Act: attempt to start a new creation on the same chest via interact
        player.setSneaking(true);
        ItemStack item = new ItemStack(Material.COBBLESTONE);
        player.getInventory().setItemInMainHand(item);
        PlayerInteractEvent attempt = new PlayerInteractEvent(
                player,
                Action.LEFT_CLICK_BLOCK,
                item,
                world.getBlockAt(existing.getChestLocation()),
                BlockFace.NORTH,
                EquipmentSlot.HAND
        );
        server.getPluginManager().callEvent(attempt);

        // Assert: no creation prompts/messages should be sent
        server.getScheduler().performTicks(5);
        assertNull(player.nextMessage(), "No creation messages should be sent when interacting with an existing ShopRevanced chest");
    }

    @Test
    void creationTimesOutAfter30Seconds_withoutFinishing() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();
        player.setOp(true);

        // Enable chest creation
        setConfig("allowCreateMethodChest", true);

        // Place chest with free space to the NORTH for sign placement
        Location chestLoc = new Location(world, 52, 65, 10);
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);
        world.getBlockAt(chestLoc.clone().add(0, 0, -1)).setType(Material.AIR);
        stubCalculateBlockFaceForSign(BlockFace.NORTH);

        // Start creation by sneaking and left-clicking the chest with an item in hand
        player.setSneaking(true);
        ItemStack item = new ItemStack(Material.DIRT);
        player.getInventory().setItemInMainHand(item);
        PlayerInteractEvent startCreate = new PlayerInteractEvent(
                player,
                Action.LEFT_CLICK_BLOCK,
                item,
                chestBlock,
                BlockFace.NORTH,
                EquipmentSlot.HAND
        );
        server.getPluginManager().callEvent(startCreate);

        // Drain initial creation messages
        while (player.nextMessage() != null) {}

        // Ensure any async tasks triggered by scheduler are processed (timeout check is an async task)
        server.getScheduler().waitAsyncTasksFinished();

        assertEquals("§7The shop you started to create at (52, 65, 10) has timed out.", player.nextMessage(), "Player should be sent timeout message");

        // Ensure no ShopRevanced was created/registered for chest
        assertNull(getPlugin().getShopRevancedHandler().getShopByChest(chestBlock), "ShopRevanced should not be created when creation times out");
    }
}







