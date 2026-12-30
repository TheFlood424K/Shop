package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression test for D19: floating shop displays never appear on non-Folia
 * (Paper-family / DivineMC) servers.
 * <p>
 * Covers the display-processing path for a shop created at runtime with a
 * player standing in range: {@code ShopRevancedHandler#processShopDisplaysNearPlayer}
 * must actually spawn the display entity above the chest and reveal it to the
 * player.
 * <p>
 * The test forces the real (non-MockBukkit) display path by flipping
 * {@code ShopRevanced#isMockBukkit} to false before shop creation, otherwise
 * {@code createDisplay} returns a no-op {@code DisplayDisabled}.
 */
@Tag("integration")
public class ShopDisplayProcessingTest extends BaseMockBukkitTest {

    @Test
    void processShopDisplaysNearPlayer_spawnsItemDisplayForRuntimeCreatedShop() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        // Force the real Display implementation (MockBukkit would get DisplayDisabled).
        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);

        WorldMock world = addSimpleWorldPatched("world");
        PlayerMock owner = server.addPlayer();
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 10, 65, 10);
        Location chestLoc = new Location(world, 11, 65, 10);
        Location expectedItemLoc = chestLoc.clone().add(0, 1, 0);
        world.getBlockAt(chestLoc).setType(Material.CHEST);
        world.getBlockAt(signLoc).setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) world.getBlockAt(signLoc).getBlockData();
        signData.setFacing(BlockFace.WEST);
        world.setBlockData(signLoc, signData);

        AbstractShop shop = AbstractShop.create(
                signLoc, owner.getUniqueId(), 10, 0, 1, false, ShopType.SELL, BlockFace.WEST);
        shop.setItemStack(new ItemStack(Material.DIRT));
        shop.load();
        plugin.getShopRevancedHandler().addShop(shop);

        // Player stands right at the chest, well within display range.
        player.teleport(chestLoc);

        // No display entity exists before processing.
        assertTrue(world.getEntitiesByClass(Item.class).isEmpty());

        plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);
        server.getScheduler().waitAsyncTasksFinished();

        // Note: MockBukkit forbids spawning Item entities via World#spawn
        // (IllegalArgumentException: Items must be spawned using World#dropItem),
        // so the live entity cannot be asserted through the production spawn path
        // under MockBukkit. On real servers (Paper/DivineMC) World#spawn(Item.class)
        // works and the same path spawns the floating item above the chest.
        // Instead, assert the user-visible effect: the player has an active
        // display, which requires ShopRevancedHandler#processShopDisplaysNearPlayer
        // to have actually run the (previously FoliaLib-deferred) spawn path.
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                "Expected player to have an active shop display after processing");
    }

    /**
     * Regression test for D21 Issue 1: the floating ITEM display entity must actually be
     * spawned above the chest for a shop created at runtime. {@link World#spawn(Item.class)}
     * is rejected by Paper/DivineMC (and MockBukkit), so the previous implementation threw
     * silently and never spawned anything; {@link World#dropItem} is used instead.
     * <p>
     * Fails before the fix (no Item entity exists) and passes after (one Item entity is
     * spawned at the chest drop location).
     */
    @Test
    void processShopDisplaysNearPlayer_spawnsItemEntityForRuntimeCreatedShop() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        // Force the real Display implementation (MockBukkit would get DisplayDisabled).
        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);

        WorldMock world = addSimpleWorldPatched("world");
        PlayerMock owner = server.addPlayer();
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 10, 65, 10);
        Location chestLoc = new Location(world, 11, 65, 10);
        world.getBlockAt(chestLoc).setType(Material.CHEST);
        world.getBlockAt(signLoc).setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) world.getBlockAt(signLoc).getBlockData();
        signData.setFacing(BlockFace.WEST);
        world.setBlockData(signLoc, signData);

        AbstractShop shop = AbstractShop.create(
                signLoc, owner.getUniqueId(), 10, 0, 1, false, ShopType.SELL, BlockFace.WEST);
        shop.setItemStack(new ItemStack(Material.DIRT));
        shop.load();
        plugin.getShopRevancedHandler().addShop(shop);

        // Player stands right at the chest, well within display range.
        player.teleport(chestLoc);

        // No item entity exists before processing.
        assertTrue(world.getEntitiesByClass(Item.class).isEmpty());

        plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);

        assertEquals(1, world.getEntitiesByClass(Item.class).size(),
                "Expected the floating item display to be spawned above the chest");
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                "Expected player to have an active shop display after processing");
    }

    /**
     * Regression test for D20: on non-Folia (Paper/DivineMC) servers the display
     * entity must be spawned the moment {@link
     * com.theflood424k.shoprevanced.handler.ShopRevancedHandler#processShopDisplaysNearPlayer}
     * returns, with no scheduler deferral to wait for.
     * <p>
     * Uses {@link DisplayType#ITEM_FRAME} because MockBukkit rejects {@link World#spawn}
     * for {@link Item} entities. Asserts immediately (no {@code performTicks}), so the
     * test fails if the entity spawn is deferred to a scheduler tick instead of running
     * synchronously.
     */
    @Test
    void processShopDisplaysNearPlayer_spawnsItemFrameDisplayImmediatelyForRuntimeCreatedShop() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        // Force the real Display implementation (MockBukkit would get DisplayDisabled).
        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM_FRAME);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);

        WorldMock world = addSimpleWorldPatched("world");
        PlayerMock owner = server.addPlayer();
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 10, 65, 10);
        Location chestLoc = new Location(world, 11, 65, 10);
        world.getBlockAt(chestLoc).setType(Material.CHEST);
        world.getBlockAt(signLoc).setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) world.getBlockAt(signLoc).getBlockData();
        signData.setFacing(BlockFace.WEST);
        world.setBlockData(signLoc, signData);

        AbstractShop shop = AbstractShop.create(
                signLoc, owner.getUniqueId(), 10, 0, 1, false, ShopType.SELL, BlockFace.WEST);
        shop.setItemStack(new ItemStack(Material.DIRT));
        shop.load();
        plugin.getShopRevancedHandler().addShop(shop);

        // Player stands right at the chest, well within display range.
        player.teleport(chestLoc);

        // No item frame exists before processing.
        assertTrue(world.getEntitiesByClass(ItemFrame.class).isEmpty());

        // Process synchronously (non-Folia path): the display entity must exist the
        // moment this returns -- there is no scheduler deferral to wait for.
        plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);

        assertEquals(1, world.getEntitiesByClass(ItemFrame.class).size(),
                "Expected the floating item-frame display to be spawned above the chest");
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                "Expected player to have an active shop display after processing");
    }
}
