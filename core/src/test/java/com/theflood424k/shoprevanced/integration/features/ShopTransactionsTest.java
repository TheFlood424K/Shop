package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.testsupport.ShopCreationFlowTestUtil;
import com.theflood424k.shoprevanced.util.InventoryUtils;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import com.theflood424k.shoprevanced.util.Transaction;
import com.theflood424k.shoprevanced.util.TransactionError;
import com.theflood424k.shoprevanced.shop.ShopType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;

import java.util.UUID;

@Tag("integration")
public class ShopTransactionsTest extends BaseMockBukkitTest {

    private ServerMock server;
    private World world;
    private PlayerMock owner;

    @BeforeEach
    void setup() {
        server = getServer();
        world = server.addSimpleWorld("world");
        owner = server.addPlayer();
        owner.setOp(true);
        owner.setSneaking(false);
    }

    private AbstractShop createInitializedShopAt(Location chestLoc) {
        return ShopCreationFlowTestUtil.createShop(server, getPlugin(), owner, world, chestLoc, new ItemStack(Material.DIRT), "sell", 8, "1");
    }
    
    @Test
    void sign_rightClick_other_performTransaction() {
        // Ensure mapping for transact is RIGHT_CLICK_SIGN by default
        AbstractShop shop = createInitializedShopAt(new Location(world, 54, 65, 10));
        // For this test, no need to spy, use real executeClickAction to drive TransactionHandler path
        
        PlayerMock other = server.addPlayer();
        other.setOp(false);
        setConfig("usePerms", false);

        Block signBlock = shop.getSignLocation().getBlock();
        PlayerInteractEvent event = new PlayerInteractEvent(other, Action.RIGHT_CLICK_BLOCK, other.getInventory().getItemInMainHand(), signBlock, BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);

        assertEquals("§cYou do not have sufficient funds to buy from this shop.", waitForNextMessage(other));
        assertNull(owner.nextMessage(), "No chat message expected for owner");

        // add funds to other player
        other.getInventory().addItem(new ItemStack(Material.EMERALD, 10));

        event = new PlayerInteractEvent(other, Action.RIGHT_CLICK_BLOCK, other.getInventory().getItemInMainHand(), signBlock, BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);

        assertEquals("§cThis shop is out of stock.", waitForNextMessage(other));
        assertEquals("§c[Shop] Your selling shop at <(54, 65, 9)> is out of stock.", waitForNextMessage(owner));
        // ShopRevanced sign should also show out of stock color/text
        assertEquals("§4§l[sell shop]", shop.getSignLines()[0]);
        // add stock to ShopRevanced
        shop.getChestLocation().getChunk().load(true); // chest location is null if chunk is not loaded for MockBukkit
        shop.getInventory().addItem(new ItemStack(Material.DIRT, 8));
        shop.updateStock();
        // ShopRevanced sign should now show in stock color/text
        assertTrue(shop.getSignLines()[0].contains("§l[sell shop]"), "in stock sign line: " + shop.getSignLines()[0]);

        // Make sure we setup inventories correctly and verify the current contents
        assertEquals(0, InventoryUtils.getAmount(other.getInventory(), new ItemStack(Material.DIRT)));
        assertEquals(10, InventoryUtils.getAmount(other.getInventory(), new ItemStack(Material.EMERALD)));

        assertEquals(8, InventoryUtils.getAmount(shop.getInventory(), new ItemStack(Material.DIRT)));
        assertEquals(0, InventoryUtils.getAmount(shop.getInventory(), new ItemStack(Material.EMERALD)));

        // Trigger the real purchase
        event = new PlayerInteractEvent(other, Action.RIGHT_CLICK_BLOCK, other.getInventory().getItemInMainHand(), signBlock, BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);

        assertEquals(8, InventoryUtils.getAmount(other.getInventory(), new ItemStack(Material.DIRT)));
        assertEquals(9, InventoryUtils.getAmount(other.getInventory(), new ItemStack(Material.EMERALD)));
        String msg = waitForNextMessage(other);
        assertTrue(msg.startsWith("§7You bought §f8 "), "§7You bought §f8 " + msg);
        assertTrue(msg.contains("from Player0 for"), "from Player0 for: " + msg);
        assertTrue(msg.contains("Emerald§7."), "Emerald§7." + msg);

        assertEquals(0, InventoryUtils.getAmount(shop.getInventory(), new ItemStack(Material.DIRT)));
        assertEquals(1, InventoryUtils.getAmount(shop.getInventory(), new ItemStack(Material.EMERALD)));
        String msg2 = waitForNextMessage(owner);
        assertTrue(msg2.startsWith("§7Player1 bought §f8 "), "§7Player1 bought §f8 " + msg2);
        assertTrue(msg2.contains("from you for"), "from you for: " + msg2);
        assertTrue(msg2.contains("Emerald§7 at §f(54, 65, 9)§7."), "Emerald§7 at §f(54, 65, 9)§7." + msg2);
    }

    @Test
    void unresolvedHeadCancelsDirectSignTransactionBeforeAdminDelivery() {
        AbstractShop shop = createInitializedShopAt(new Location(world, 60, 65, 10));
        UUID headOwner = UUID.fromString("12345678-1234-1234-1234-000000000010");
        shop.setItemStack(new ItemStack(Material.PLAYER_HEAD, 8));
        shop.setPendingHeadOwner(headOwner);
        shop.setAdmin(true);
        PlayerMock buyer = server.addPlayer();
        buyer.setOp(false);
        buyer.getInventory().addItem(new ItemStack(Material.EMERALD, 10));
        setConfig("usePerms", false);

        PlayerInteractEvent event = new PlayerInteractEvent(buyer, Action.RIGHT_CLICK_BLOCK,
                buyer.getInventory().getItemInMainHand(), shop.getSignLocation().getBlock(),
                BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);

        assertEquals(10, InventoryUtils.getAmount(buyer.getInventory(), new ItemStack(Material.EMERALD)));
        assertEquals(0, InventoryUtils.getAmount(buyer.getInventory(), new ItemStack(Material.PLAYER_HEAD)));
        assertEquals(0, InventoryUtils.getAmount(owner.getInventory(), new ItemStack(Material.EMERALD)));
    }

    @Test
    void cachedHeadTransactionSucceedsWithResolvedIdentity() {
        AbstractShop shop = createInitializedShopAt(new Location(world, 62, 65, 10));
        UUID headOwner = UUID.fromString("12345678-1234-1234-1234-000000000011");
        PlayerHeadCache.seedFromFile(headOwner, "Alex", "resolved-transaction-texture");
        shop.getChestLocation().getChunk().load(true);
        shop.setItemStack(new ItemStack(Material.PLAYER_HEAD, 8));
        shop.setPendingHeadOwner(headOwner);
        ItemStack stockedHead = new ItemStack(Material.PLAYER_HEAD, 8);
        assertTrue(PlayerHeadCache.attachCompleteProfile(stockedHead, headOwner));
        shop.getInventory().addItem(stockedHead);
        PlayerMock buyer = server.addPlayer();
        buyer.setOp(false);
        buyer.getInventory().addItem(new ItemStack(Material.EMERALD, 10));

        Transaction transaction = new Transaction(buyer, shop, ShopType.SELL);
        transaction.negotiatePurchase();

        assertEquals(TransactionError.NONE, transaction.execute());
        assertEquals(8, InventoryUtils.getAmount(buyer.getInventory(), stockedHead));
        assertEquals(9, InventoryUtils.getAmount(buyer.getInventory(), new ItemStack(Material.EMERALD)));
        assertEquals(1, InventoryUtils.getAmount(shop.getInventory(), new ItemStack(Material.EMERALD)));
        assertEquals(0, InventoryUtils.getAmount(shop.getInventory(), stockedHead));
    }
}






