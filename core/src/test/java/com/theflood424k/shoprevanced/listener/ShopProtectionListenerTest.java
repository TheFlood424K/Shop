package com.theflood424k.shoprevanced.listener;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.handler.LogHandler;
import com.theflood424k.shoprevanced.handler.ShopRevancedHandler;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.util.ShopRevancedCreationProcess;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopProtectionListenerTest {

    private ShopRevanced plugin;
    private ShopRevancedHandler handler;
    private LogHandler logHandler;
    private ShopCreationProcessManager creationProcessManager;
    private ShopProtectionListener listener;

    @BeforeEach
    void setUp() {
        plugin = Mockito.mock(ShopRevanced.class);
        handler = Mockito.mock(ShopRevancedHandler.class);
        logHandler = Mockito.mock(LogHandler.class);
        creationProcessManager = Mockito.mock(ShopCreationProcessManager.class);
        when(plugin.getShopRevancedHandler()).thenReturn(handler);
        when(plugin.getLogHandler()).thenReturn(logHandler);
        listener = new ShopProtectionListener(plugin, creationProcessManager);
    }

    @DisplayName("shopDestroy: sign block, shop null → returns early")
    @Test
    void shopDestroy_signShopNull_returnsEarly() {
        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(Mockito.mock(WallSign.class));
        when(block.getLocation()).thenReturn(Mockito.mock(Location.class));
        when(plugin.getShopRevancedHandler().getShop(any())).thenReturn(null);

        listener.shopDestroy(event);

        verify(event, never()).setCancelled(true);
    }

    @DisplayName("shopDestroy: owner breaks own shop, no destroy cost → deletes shop")
    @Test
    void shopDestroy_ownerBreaksOwnShop_deletesShop() {
        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(Mockito.mock(WallSign.class));
        when(block.getLocation()).thenReturn(Mockito.mock(Location.class));
        when(shop.getOwnerName()).thenReturn("testPlayer");
        when(player.getName()).thenReturn("testPlayer");
        when(shop.isFakeSign()).thenReturn(false);
        when(shop.isInitialized()).thenReturn(true);
        java.util.UUID ownerUuid = java.util.UUID.randomUUID();
        when(shop.getOwnerUUID()).thenReturn(ownerUuid);
        when(shop.getType()).thenReturn(com.theflood424k.shoprevanced.shop.ShopType.BUY);
        when(shop.getSignLocation()).thenReturn(Mockito.mock(Location.class));
        when(shop.getChestLocation()).thenReturn(Mockito.mock(Location.class));
        when(plugin.getShopRevancedHandler().getShop(any())).thenReturn(shop);
        when(plugin.getDestroyShopRequiresSneak()).thenReturn(false);
        when(plugin.usePerms()).thenReturn(false);
        when(plugin.returnCreationCost()).thenReturn(false);
        when(plugin.getCreationCost()).thenReturn(0.0);
        when(plugin.getServer()).thenReturn(Mockito.mock(org.bukkit.Server.class));
        when(plugin.getServer().getPluginManager()).thenReturn(Mockito.mock(org.bukkit.plugin.PluginManager.class));

        listener.shopDestroy(event);

        verify(shop).delete();
    }

    @DisplayName("shopDestroy: chest in creation process, owner second break → cancels process")
    @Test
    void shopDestroy_chestCreationProcessOwnerSecondBreak_cancelsProcess() {
        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        ShopRevancedCreationProcess process = Mockito.mock(ShopRevancedCreationProcess.class);
        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(null);
        when(block.getLocation()).thenReturn(Mockito.mock(Location.class));
        when(plugin.getShopRevancedHandler().isChest(block)).thenReturn(true);
        when(creationProcessManager.getShopRevancedCreationProcessByChest(any())).thenReturn(process);
        java.util.UUID playerUuid = java.util.UUID.randomUUID();
        when(process.getPlayerUUID()).thenReturn(playerUuid);
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(process.isSignCreation()).thenReturn(false);
        when(process.isAwaitingItemSelection()).thenReturn(false);
        when(process.wasJustInteracted()).thenReturn(false);
        when(process.isDestroyArmed()).thenReturn(true);

        listener.shopDestroy(event);

        verify(creationProcessManager).cancelShopRevancedCreationProcess(player);
    }

    @DisplayName("onShopExpansion: chest placed next to shop by owner → fires resize event")
    @Test
    void onShopExpansion_chestNextToShop_owner_firesResizeEvent() {
        try (MockedStatic<org.bukkit.Bukkit> bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            BlockPlaceEvent event = Mockito.mock(BlockPlaceEvent.class);
            Block block = Mockito.mock(Block.class);
            Player player = Mockito.mock(Player.class);
            AbstractShop shop = Mockito.mock(AbstractShop.class);
            org.bukkit.plugin.PluginManager pm = Mockito.mock(org.bukkit.plugin.PluginManager.class);
            bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(pm);

            when(event.getBlockPlaced()).thenReturn(block);
            when(event.getPlayer()).thenReturn(player);
            when(block.getType()).thenReturn(org.bukkit.Material.CHEST);
            when(plugin.getShopRevancedHandler().isChest(block)).thenReturn(true);
            when(plugin.getShopRevancedHandler().getShopTouchingBlock(block)).thenReturn(shop);
            Location chestLocation = Mockito.mock(Location.class);
            Block chestBlock = Mockito.mock(Block.class);
            when(shop.getChestLocation()).thenReturn(chestLocation);
            when(chestLocation.getBlock()).thenReturn(chestBlock);
            when(chestBlock.getType()).thenReturn(org.bukkit.Material.CHEST);
            java.util.UUID ownerUuid2 = java.util.UUID.randomUUID();
            when(shop.getOwnerUUID()).thenReturn(ownerUuid2);
            when(player.getUniqueId()).thenReturn(ownerUuid2);

            listener.onShopExpansion(event);

            verify(pm).callEvent(any(org.bukkit.event.Event.class));
        }
    }

    @AfterEach
    void resetGriefPreventionStatics() throws Exception {
        // Clear the static GP instance so it cannot leak into other test classes.
        Field instanceField = GriefPrevention.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    private void installMockGP(UUID claimOwnerUUID) throws Exception {
        GriefPrevention gpMock = Mockito.mock(GriefPrevention.class);
        DataStore dataStoreMock = Mockito.mock(DataStore.class);
        Claim claimMock = Mockito.mock(Claim.class);

        Field instanceField = GriefPrevention.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, gpMock);

        Field dataStoreField = GriefPrevention.class.getDeclaredField("dataStore");
        dataStoreField.setAccessible(true);
        dataStoreField.set(gpMock, dataStoreMock);

        when(dataStoreMock.getClaimAt(any(Location.class), eq(false), isNull(Claim.class)))
                .thenReturn(claimMock);
        when(claimMock.getOwnerID()).thenReturn(claimOwnerUUID);
    }

    @DisplayName("shopDestroy: foreign shop on own claim, claim owner breaks sign → shop deleted")
    @Test
    void shopDestroy_foreignShop_signClaimOwnerRemovesShop() throws Exception {
        when(plugin.isGriefPreventionIntegrationEnabled()).thenReturn(true);
        when(plugin.getDestroyShopRequiresSneak()).thenReturn(false);
        when(plugin.usePerms()).thenReturn(false);
        when(plugin.getServer()).thenReturn(Mockito.mock(org.bukkit.Server.class));
        when(plugin.getServer().getPluginManager()).thenReturn(Mockito.mock(org.bukkit.plugin.PluginManager.class));

        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        Location signLoc = Mockito.mock(Location.class);
        UUID playerUuid = UUID.randomUUID();

        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(Mockito.mock(WallSign.class));
        when(block.getLocation()).thenReturn(signLoc);
        when(plugin.getShopRevancedHandler().getShop(any())).thenReturn(shop);
        when(shop.getOwnerName()).thenReturn("otherPlayer");
        when(player.getName()).thenReturn("claimOwner");
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(shop.isFakeSign()).thenReturn(false);
        when(shop.isInitialized()).thenReturn(true);
        when(shop.getType()).thenReturn(com.theflood424k.shoprevanced.shop.ShopType.BUY);
        when(shop.getSignLocation()).thenReturn(signLoc);

        installMockGP(playerUuid); // player owns the claim at signLoc

        listener.shopDestroy(event);

        verify(shop).delete();
        verify(event, never()).setCancelled(true);
    }

    @DisplayName("shopDestroy: foreign shop on someone else's claim, non-claim-owner breaks sign → blocked")
    @Test
    void shopDestroy_foreignShop_signNonClaimOwnerBlocked() throws Exception {
        when(plugin.isGriefPreventionIntegrationEnabled()).thenReturn(true);
        when(plugin.getDestroyShopRequiresSneak()).thenReturn(false);
        when(plugin.usePerms()).thenReturn(false);
        when(plugin.getServer()).thenReturn(Mockito.mock(org.bukkit.Server.class));
        when(plugin.getServer().getPluginManager()).thenReturn(Mockito.mock(org.bukkit.plugin.PluginManager.class));

        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        Location signLoc = Mockito.mock(Location.class);
        UUID playerUuid = UUID.randomUUID();
        UUID claimOwnerUuid = UUID.randomUUID();

        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(Mockito.mock(WallSign.class));
        when(block.getLocation()).thenReturn(signLoc);
        when(plugin.getShopRevancedHandler().getShop(any())).thenReturn(shop);
        when(shop.getOwnerName()).thenReturn("otherPlayer");
        when(player.getName()).thenReturn("notClaimOwner");
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(shop.isFakeSign()).thenReturn(false);
        when(shop.isInitialized()).thenReturn(true);
        when(shop.getType()).thenReturn(com.theflood424k.shoprevanced.shop.ShopType.BUY);
        when(shop.getSignLocation()).thenReturn(signLoc);

        installMockGP(claimOwnerUuid); // claim belongs to someone else

        listener.shopDestroy(event);

        verify(event).setCancelled(true);
        verify(shop, never()).delete();
    }

    @DisplayName("shopDestroy: foreign shop double chest, claim owner breaks initial chest → allowed")
    @Test
    void shopDestroy_foreignShopDoubleChest_claimOwnerAllowed() throws Exception {
        when(plugin.isGriefPreventionIntegrationEnabled()).thenReturn(true);

        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        Location loc = Mockito.mock(Location.class);
        Inventory inventory = Mockito.mock(org.bukkit.inventory.Inventory.class);
        DoubleChest doubleChest = Mockito.mock(DoubleChest.class);
        UUID playerUuid = UUID.randomUUID();

        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(null);
        when(block.getLocation()).thenReturn(loc);
        when(plugin.getShopRevancedHandler().isChest(block)).thenReturn(true);
        when(creationProcessManager.getShopRevancedCreationProcessByChest(any())).thenReturn(null);
        when(plugin.getShopRevancedHandler().getShopByChest(block)).thenReturn(shop);
        org.bukkit.block.BlockState state = Mockito.mock(org.bukkit.block.BlockState.class, Mockito.withSettings().extraInterfaces(InventoryHolder.class));
        InventoryHolder holder = (InventoryHolder) state;
        when(block.getState()).thenReturn(state);
        when(holder.getInventory()).thenReturn(inventory);
        when(holder.getInventory()).thenReturn(inventory);
        when(inventory.getHolder()).thenReturn(doubleChest);
        when(shop.getChestLocation()).thenReturn(loc);
        when(shop.getOwnerUUID()).thenReturn(UUID.randomUUID()); // foreign shop
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(shop.getSignLocation()).thenReturn(loc);

        installMockGP(playerUuid); // player owns the claim at the shop location

        listener.shopDestroy(event);

        verify(shop).sendEffects(false, player);
        verify(shop, never()).delete();
    }

    @DisplayName("shopDestroy: foreign shop chest, claim owner breaks chest → allowed")
    @Test
    void shopDestroy_foreignShopChest_claimOwnerAllowed() throws Exception {
        when(plugin.isGriefPreventionIntegrationEnabled()).thenReturn(true);

        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        Location loc = Mockito.mock(Location.class);
        Inventory inventory = Mockito.mock(org.bukkit.inventory.Inventory.class);
        UUID playerUuid = UUID.randomUUID();

        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(null);
        when(block.getLocation()).thenReturn(loc);
        when(plugin.getShopRevancedHandler().isChest(block)).thenReturn(true);
        when(creationProcessManager.getShopRevancedCreationProcessByChest(any())).thenReturn(null);
        when(plugin.getShopRevancedHandler().getShopByChest(block)).thenReturn(shop);
        org.bukkit.block.BlockState state = Mockito.mock(org.bukkit.block.BlockState.class, Mockito.withSettings().extraInterfaces(InventoryHolder.class));
        InventoryHolder holder = (InventoryHolder) state;
        when(block.getState()).thenReturn(state);
        when(holder.getInventory()).thenReturn(inventory);
        when(holder.getInventory()).thenReturn(inventory);
        when(inventory.getHolder()).thenReturn(null); // not a double chest
        when(shop.getOwnerUUID()).thenReturn(UUID.randomUUID()); // foreign shop
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(shop.getSignLocation()).thenReturn(loc);

        installMockGP(playerUuid); // player owns the claim at the shop location

        listener.shopDestroy(event);

        verify(shop).sendEffects(false, player);
        verify(shop, never()).delete();
    }

    @DisplayName("shopDestroy: foreign shop chest, non-claim-owner remains blocked")
    @Test
    void shopDestroy_foreignShopChest_nonClaimOwnerBlocked() throws Exception {
        when(plugin.isGriefPreventionIntegrationEnabled()).thenReturn(true);

        BlockBreakEvent event = Mockito.mock(BlockBreakEvent.class);
        Block block = Mockito.mock(Block.class);
        Player player = Mockito.mock(Player.class);
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        Location loc = Mockito.mock(Location.class);
        Inventory inventory = Mockito.mock(org.bukkit.inventory.Inventory.class);
        UUID playerUuid = UUID.randomUUID();
        UUID claimOwnerUuid = UUID.randomUUID();

        when(event.getBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(block.getBlockData()).thenReturn(null);
        when(block.getLocation()).thenReturn(loc);
        when(plugin.getShopRevancedHandler().isChest(block)).thenReturn(true);
        when(creationProcessManager.getShopRevancedCreationProcessByChest(any())).thenReturn(null);
        when(plugin.getShopRevancedHandler().getShopByChest(block)).thenReturn(shop);
        org.bukkit.block.BlockState state = Mockito.mock(org.bukkit.block.BlockState.class, Mockito.withSettings().extraInterfaces(InventoryHolder.class));
        InventoryHolder holder = (InventoryHolder) state;
        when(block.getState()).thenReturn(state);
        when(holder.getInventory()).thenReturn(inventory);
        when(holder.getInventory()).thenReturn(inventory);
        when(inventory.getHolder()).thenReturn(null);
        when(shop.getOwnerUUID()).thenReturn(UUID.randomUUID()); // foreign shop
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(shop.getSignLocation()).thenReturn(loc);

        installMockGP(claimOwnerUuid); // claim belongs to someone else

        listener.shopDestroy(event);

        verify(shop, never()).sendEffects(false, player);
        verify(shop, never()).delete();
    }
}
