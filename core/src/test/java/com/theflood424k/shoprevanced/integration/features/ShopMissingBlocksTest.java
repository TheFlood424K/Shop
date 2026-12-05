package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.testsupport.ShopCreationFlowTestUtil;
import com.theflood424k.shoprevanced.util.PricePair;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;


@Tag("integration")
public class ShopMissingBlocksTest extends BaseMockBukkitTest {

    // Note: We intentionally do not test a null signLocation, as constructing a ShopRevanced
    // with a null sign is not supported by public creation APIs and would NPE during
    // construction (display initialization). The remaining tests exercise the new
    // defensive branches added to load()/updateSign().

    @Test
    void load_returnsFalse_whenSignBlockIsAir() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 5, 65, 5);
        world.getBlockAt(signLoc).setType(Material.AIR);

        AbstractShop shop = AbstractShop.create(signLoc, player.getUniqueId(), 10, 0, 1, false, ShopType.SELL, null);
        assertNotNull(shop);

        boolean loaded = shop.load();
        assertFalse(loaded, "shop.load() should return false when sign block is AIR");
    }

    @Test
    void load_returnsFalse_whenSignBlockIsNotWallSign() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 6, 65, 5);
        world.getBlockAt(signLoc).setType(Material.OAK_SIGN); // standing sign, not a WallSign

        AbstractShop shop = AbstractShop.create(signLoc, player.getUniqueId(), 10, 0, 1, false, ShopType.SELL, null);
        assertNotNull(shop);

        boolean loaded = shop.load();
        assertFalse(loaded, "shop.load() should return false when sign block is not a WallSign");
    }

    @Test
    void load_returnsFalse_whenChestBehindSignIsInvalid() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 7, 65, 5);
        Block signBlock = world.getBlockAt(signLoc);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign data = (WallSign) signBlock.getBlockData();
        data.setFacing(BlockFace.NORTH);
        world.setBlockData(signLoc, data);

        // Place a non-container behind the sign (opposite of facing)
        Block behind = signBlock.getRelative(BlockFace.NORTH.getOppositeFace());
        behind.setType(Material.STONE);

        AbstractShop shop = AbstractShop.create(signLoc, player.getUniqueId(), 10, 0, 1, false, ShopType.SELL, null);
        assertNotNull(shop);

        boolean loaded = shop.load();
        assertFalse(loaded, "shop.load() should return false when the block behind a valid WallSign is not a valid container");
    }

    @Test
    void updateSign_deletesShop_whenSignBlockNotASign() {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        // Create a valid ShopRevanced via chest flow helper so it is registered
        AbstractShop shop = ShopCreationFlowTestUtil.createShop(server, getPlugin(), player, world, 12, 65, 12, new org.bukkit.inventory.ItemStack(Material.DIRT), "sell", 8, "1");
        assertNotNull(shop);
        Location signLoc = shop.getSignLocation();
        assertNotNull(getPlugin().getShopRevancedHandler().getShop(signLoc), "ShopRevanced should be registered");

        // Corrupt the sign block so it is no longer a Sign
        world.getBlockAt(signLoc).setType(Material.DIRT);
        world.loadChunk(signLoc.getChunk());

        // Trigger updateSign, which should catch the ClassCastException and delete the ShopRevanced
        shop.updateSign(true);
        server.getScheduler().waitAsyncTasksFinished();

        assertNull(getPlugin().getShopRevancedHandler().getShop(signLoc), "ShopRevanced should be deleted when updateSign detects non-Sign block at sign location");
        assertTrue(world.getBlockAt(signLoc).getType() == Material.DIRT, "Sign block should remain dirt");
    }

    @Test
    void load_catchesException_andDeletes() throws Exception {
        ServerMock server = getServer();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();

        // Create a valid ShopRevanced first so construction succeeds and it is registered
        AbstractShop realShop = ShopCreationFlowTestUtil.createShop(server, getPlugin(), player, world, 44, 65, 12, new org.bukkit.inventory.ItemStack(Material.DIRT), "sell", 8, "1");
        assertNotNull(realShop);
        Location originalSignLoc = realShop.getSignLocation();
        assertNotNull(getPlugin().getShopRevancedHandler().getShop(originalSignLoc), "ShopRevanced should be registered prior to test");

        // Spy the real ShopRevanced and force an exception during the load cycle
        AbstractShop shop = Mockito.spy(realShop);
        Mockito.doThrow(new RuntimeException("Simulated exception during updateStock"))
                .when(shop).updateStock();

        boolean loaded = shop.load();
        assertFalse(loaded, "shop.load() should catch unexpected exceptions and return false");
        assertNull(getPlugin().getShopRevancedHandler().getShop(originalSignLoc), "No ShopRevanced should be registered at the sign location when creation fails");
    }

    @Test
    void createShop_returnsNull_whenLoadFails_dueToMismatchedSignAndChest() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();
        World world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer();
        player.setOp(true);

        // Prepare a valid chest far from the sign
        Location chestLoc = new Location(world, 20, 65, 20);
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);

        // Prepare a WallSign that does NOT face the chest (and with a non-container behind it)
        Location signLoc = new Location(world, 30, 65, 30);
        Block signBlock = world.getBlockAt(signLoc);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign data = (WallSign) signBlock.getBlockData();
        data.setFacing(BlockFace.NORTH);
        world.setBlockData(signLoc, data);
        // Ensure behind-the-sign is not a valid container
        signBlock.getRelative(BlockFace.SOUTH).setType(Material.STONE);

        PricePair pricePair = new PricePair(10, 0);
        AbstractShop created = plugin.getShopRevancedCreationUtil().createShop(
                player,
                chestBlock,
                signBlock,
                pricePair,
                1,
                false,
                ShopType.SELL,
                BlockFace.NORTH,
                false
        );

        assertNull(created, "ShopRevancedCreationUtil.createShop should return null when shop.load() fails due to invalid/mismatched blocks");
        assertNull(plugin.getShopRevancedHandler().getShop(signLoc), "No ShopRevanced should be registered at the sign location when creation fails");
    }
}









