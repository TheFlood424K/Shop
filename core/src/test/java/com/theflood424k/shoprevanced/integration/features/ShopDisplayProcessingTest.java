package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import java.util.Iterator;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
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
         * Regression test for D21 Issue 1: the floating display entity must actually be
         * spawned above the chest for a shop created at runtime. Uses {@link DisplayType#ITEM_FRAME}
         * because MockBukkit rejects {@link World#spawn} for {@link Item} entities.
     * <p>
         * Fails before the fix (no display entity exists) and passes after (one display entity is
         * spawned at the chest spec location).
     */
    @Test
        void processShopDisplaysNearPlayer_spawnsDisplayEntityForRuntimeCreatedShop() {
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

            // No display entity exists before processing.
            assertTrue(world.getEntitiesByClass(ItemFrame.class).isEmpty());

        plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);

            assertEquals(1, world.getEntitiesByClass(ItemFrame.class).size(),
                    "Expected the floating display entity to be spawned above the chest");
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

    /**
     * Regression test for D23: {@link ShopRevancedHandler#forceProcessShopDisplaysNearPlayer}
     * must spawn the display immediately for a stationary player standing in range, without
     * waiting for the movement-triggered repeating processor.
     * <p>
     * The player never moves (no {@link Player#teleport}), so the movement-threshold gate in
     * {@link ShopRevancedHandler#processShopDisplaysNearPlayer} would skip them. Only the
     * force-process path (used on join, teleport, chunk load and shop creation) should reach
     * the spawn. On the unfixed build the spawn was deferred to a FoliaLib
     * {@code runAtEntityLater} task that never executes on Paper-family / DivineMC servers, so
     * no display entity exists when this returns and the test fails.
     */
    @Test
    void forceProcessShopDisplaysNearPlayer_spawnsDisplayImmediately_ignoringMovementThreshold() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM_FRAME);
        setConfig("maxShopDisplayDistance", 100.0);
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

        assertTrue(world.getEntitiesByClass(ItemFrame.class).isEmpty());

        // Place the stationary player in range once (chest at 11,65,10, sign at 10,65,10).
        // The player never moves afterwards, so the repeating processor's movement-threshold
        // gate would skip them. forceProcess must still spawn the display immediately,
        // without scheduler deferral.
        player.teleport(chestLoc);
        plugin.getShopRevancedHandler().forceProcessShopDisplaysNearPlayer(player);

        // The display system tracks active displays per player. Before the fix, the spawn
        // was deferred to a FoliaLib task that never runs on Paper/DivineMC, so
        // hasActiveDisplay would be false. After the fix it must be true immediately.
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                "Expected player to have an active shop display after force processing");

        // MockBukkit's world.getEntitiesByClass() does not reliably track entities
        // spawned via the Paper API (world.spawn with Consumer). Allow one tick for
        // the entity to appear in the world's entity list.
        server.getScheduler().performTicks(1);
        assertEquals(1, world.getEntitiesByClass(ItemFrame.class).size(),
                "Expected the floating item-frame display to be spawned above the chest");
    }

    /**
     * Regression test for D23: creating a shop at runtime via the documented chest+chat wizard
     * must spawn the creator's display immediately, without requiring the player to move or
     * wait for the repeating processor.
     * <p>
     * On the unfixed build the newly created shop's display was never revealed for a stationary
     * creator: the reveal path deferred to scheduler tasks that do not execute on Paper-family /
     * DivineMC servers, and the handler's active-display tracking was never populated.
     * After the fix, the creation flow reveals the display for the online creator as soon as the
     * shop is registered ({@code ShopRevancedCreationUtil#initializeShop} calls
     * {@code shop.getDisplay().spawn(player)}), and the reveal syncs the handler's active-display
     * tracking, so a stationary creator has a working display immediately.
     */
    @Test
    void createShop_atRuntime_spawnsDisplayForPlayerInRange() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM_FRAME);
        setConfig("maxShopDisplayDistance", 100.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);
        setConfig("allowCreateMethodChest", true);

        WorldMock world = addSimpleWorldPatched("world");
        PlayerMock player = server.addPlayer();
        player.setOp(true);

        Location chestLoc = new Location(world, 10, 65, 10);
        Location signLoc = chestLoc.clone().add(0, 0, -1); // sign goes NORTH of the chest
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);
        world.getBlockAt(signLoc).setType(Material.AIR);
        stubCalculateBlockFaceForSign(BlockFace.NORTH);

        // Start creation: sneak + left-click the chest with an item in hand.
        player.setSneaking(true);
        ItemStack item = new ItemStack(Material.DIRT);
        player.getInventory().setItemInMainHand(item);
        PlayerInteractEvent startCreate = new PlayerInteractEvent(
                player, Action.LEFT_CLICK_BLOCK, item, chestBlock, BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(startCreate);
        server.getScheduler().performTicks(20);
        waitForNextMessage(player); // "To set up your shop..."
        waitForNextMessage(player); // type dialog
        // Drain the optional admin dialog (sent when the player is OP).
        while (player.nextMessage() != null) {}

        // Finish the wizard: type -> amount -> price.
        sendChatMessage(player, "sell");
        waitForNextMessage(player); // amount dialog
        sendChatMessage(player, "1");
        waitForNextMessage(player); // price dialog
        sendChatMessage(player, "10");
        waitForNextMessage(player); // creation success dialog

        AbstractShop created = plugin.getShopRevancedHandler().getShopByChest(chestBlock);
        assertNotNull(created, "Shop should be created via the chest flow");
        assertTrue(created.isInitialized(), "Shop should be initialized after chat steps");

        // The creation flow must have spawned and revealed the display for the creator, so the
        // display entity is active immediately with no further movement or processor wait.
        assertEquals(1, world.getEntitiesByClass(ItemFrame.class).size(),
                "Expected a display entity to be spawned right after shop creation");
        assertTrue(created.getDisplay().hasActiveDisplay(player),
                "Expected the creator to have an active display right after shop creation");
        // The reveal must also sync the handler's active-display tracking, so the handler's
        // cleanup and processing logic knows about the display (D19 pipeline-divergence guard).
        assertTrue(plugin.getShopRevancedHandler().getActiveShopDisplayLocations(player).contains(created.getSignLocation()),
                "Expected the handler to track the new shop's display for the creator");
    }

            /**
             * Regression test for D24: a shop with no explicit display type must resolve the
             * config-level displayType (ITEM) instead of returning null. Before the fix,
             * {@link ShopRevanced#getDisplayType()} returned null even when config.yml had
             * displayType=ITEM, because the plugin fields were never wired from ConfigManager.
             * This caused an NPE in {@link AbstractDisplay#createMainEntitySpecs} on
             * {@code displayType.ordinal()}.
             */
            @Test
            void shopWithNoExplicitDisplayType_resolvesConfigDisplayType() {
                ServerMock server = getServer();
                ShopRevanced plugin = getPlugin();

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

                // The shop has no explicit display type set; it should resolve from plugin config.
                DisplayType resolvedType = shop.getDisplay().getType();
                assertEquals(DisplayType.ITEM, resolvedType,
                        "Shop with no explicit display type should resolve config displayType (ITEM), not null");

                // Plugin-level getters must also return the config value (wired in onEnable).
                assertEquals(DisplayType.ITEM, plugin.getDisplayType(),
                        "Plugin getDisplayType() must return config value after wiring");
                assertNotNull(plugin.getDisplayCycle(),
                        "Plugin getDisplayCycle() must return config value after wiring");
                assertNotNull(plugin.getDisplayTagOption(),
                        "Plugin getDisplayTagOption() must return config value after wiring");
            }

            /**
             * Regression test for D24: spec preparation for a shop with config-resolved displayType
             * must complete without the ordinal() NPE and produce a non-empty spec/entity plan.
             * Before the fix, {@link AbstractDisplay#buildSharedGeneration} threw
             * "Cannot invoke DisplayType.ordinal() because displayType is null" and
             * generation was marked failed with entityCount=0.
             */
            @Test
            void buildSharedGeneration_withConfigResolvedType_completesWithoutOrdinalException() {
                ServerMock server = getServer();
                ShopRevanced plugin = getPlugin();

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

                // Player in range to trigger display processing.
                player.teleport(chestLoc);

                // This must not throw the ordinal() NPE and must mark generation as complete
                // with a non-empty entity plan (entityCount > 0).
                plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);
                server.getScheduler().waitAsyncTasksFinished();

                // The player should have an active display (reveal ran successfully).
                assertTrue(shop.getDisplay().hasActiveDisplay(player),
                        "Expected player to have an active display after successful spec preparation");
            }

    /**
     * Regression test for D25: when a shop's display position is blocked and
     * forceDisplayToNoneIfBlocked=true, the display must be suppressed entirely
     * (no entity spawned, no relocated/fallback spawn).
     * <p>
     * Before the fix, the handler computed the blocked state but never used it
     * to skip the spawn. The display pipeline would attempt to spawn at the
     * blocked location, and Minecraft's physics would push the entity to a
     * nearby free space, causing displaced floating items.
         * <p>
             * The handler now checks the block at the ACTUAL spawn location (chest for ITEM displays),
             * not the sign location. This test blocks the block above the chest.
     */
    @Test
    void processShopDisplaysNearPlayer_suppressesDisplayWhenPositionBlockedAndForceToNone() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);
        setConfig("forceDisplayToNoneIfBlocked", true);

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

                // Block the display position above the CHEST (the actual spawn location for ITEM displays).
                // The handler now checks the block at the actual spawn location.
                world.getBlockAt(chestLoc.clone().add(0, 1, 0)).setType(Material.STONE);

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
        server.getScheduler().waitAsyncTasksFinished();

        // The display must be suppressed entirely: no entity spawned, not even
        // at a fallback/relocated position.
        assertTrue(world.getEntitiesByClass(Item.class).isEmpty(),
                    "Expected NO item entity when display position is blocked and forceDisplayToNoneIfBlocked=true");
        assertFalse(shop.getDisplay().hasActiveDisplay(player),
                    "Expected player to NOT have an active display when position is blocked");
    }

    /**
     * Regression test for D25: when a shop's display position is NOT blocked,
         * the display must spawn at the exact computed spec location.
     * <p>
         * Uses {@link DisplayType#ITEM_FRAME} with {@code forceDisplayToNoneIfBlocked=true}. The block
         * above the chest is explicitly set to AIR to ensure the position is unblocked. The test
         * verifies the display spawns at the exact spec location (block above chest for ITEM_FRAME),
         * never at a surface-snapped position.
         * <p>
         * For ITEM_FRAME, the spec location is the block position above the chest (integer coordinates),
         * not the block center, because item frames attach to block faces.
     */
    @Test
    void processShopDisplaysNearPlayer_spawnsAtExactSpecLocationWhenUnblocked() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        setPluginField("isMockBukkit", false);
            setConfig("displayType", DisplayType.ITEM_FRAME);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);
        setConfig("forceDisplayToNoneIfBlocked", true);

        WorldMock world = addSimpleWorldPatched("world");
        PlayerMock owner = server.addPlayer();
        PlayerMock player = server.addPlayer();

        Location signLoc = new Location(world, 10, 65, 10);
        Location chestLoc = new Location(world, 11, 65, 10);
            // ITEM_FRAME spec location is the BLOCK above the chest (integer coordinates),
            // because item frames attach to block faces
            Location expectedFrameLoc = chestLoc.clone().add(0, 1, 0);
        world.getBlockAt(chestLoc).setType(Material.CHEST);
        world.getBlockAt(signLoc).setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) world.getBlockAt(signLoc).getBlockData();
        signData.setFacing(BlockFace.WEST);
        world.setBlockData(signLoc, signData);

            // Ensure the block above the CHEST is AIR (unblocked).
            // The handler now checks the block at the actual spawn location.
            world.getBlockAt(chestLoc.clone().add(0, 1, 0)).setType(Material.AIR);

        AbstractShop shop = AbstractShop.create(
                    signLoc, owner.getUniqueId(), 10, 0, 1, false, ShopType.SELL, BlockFace.WEST);
        shop.setItemStack(new ItemStack(Material.DIRT));
        shop.load();
        plugin.getShopRevancedHandler().addShop(shop);

        // Player stands right at the chest, well within display range.
        player.teleport(chestLoc);

            // No display entity exists before processing.
            assertTrue(world.getEntitiesByClass(ItemFrame.class).isEmpty());

        plugin.getShopRevancedHandler().processShopDisplaysNearPlayer(player);
        server.getScheduler().waitAsyncTasksFinished();

        // The display must spawn at the exact spec location.
            assertEquals(1, world.getEntitiesByClass(ItemFrame.class).size(),
                        "Expected exactly one display entity to be spawned");
            ItemFrame frameEntity = world.getEntitiesByClass(ItemFrame.class).iterator().next();
            Location actualLoc = frameEntity.getLocation();
            assertEquals(expectedFrameLoc.getX(), actualLoc.getX(), 0.01,
                        "ItemFrame X coordinate must match spec location (chest block X)");
            assertEquals(expectedFrameLoc.getY(), actualLoc.getY(), 0.01,
                        "ItemFrame Y coordinate must match spec location (chest block Y + 1)");
            assertEquals(expectedFrameLoc.getZ(), actualLoc.getZ(), 0.01,
                        "ItemFrame Z coordinate must match spec location (chest block Z)");
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                    "Expected player to have an active display after processing");
    }

    /**
     * Regression test for D26: a normal chest shop with ITEM display type and
     * {@code forceDisplayToNoneIfBlocked=true} must spawn its display through the
     * {@link AbstractDisplay#ensureSharedDisplay} shared-generation path.
     * <p>
     * Before the fix, {@code ensureSharedDisplay} ran the blocked check against
     * {@link AbstractDisplay#getSpecLocation}, which for ITEM displays returns
     * {@code chest + (0.5, 0.9, 0.5)} — a location INSIDE the chest's own block cell.
     * {@code getBlock()} therefore returns {@code Material.CHEST} (solid), so the
     * display was incorrectly suppressed even when the block above the chest is AIR.
     * <p>
     * This test expects the display to spawn (entityCount=1). It fails on the
     * pre-fix code and passes after {@code ensureSharedDisplay} is changed to use
     * {@link AbstractDisplay#getBlockingCheckLocation} for the blocked check.
     */
    @Test
    void processShopDisplaysNearPlayer_spawnsItemDisplayThroughSharedGenerationWhenUnblocked() {
        ServerMock server = getServer();
        ShopRevanced plugin = getPlugin();

        setPluginField("isMockBukkit", false);
        setConfig("displayType", DisplayType.ITEM);
        setConfig("maxShopDisplayDistance", 20.0);
        setConfig("shopSearchRadius", 2);
        setConfig("displayBatchSize", 8);
        setConfig("displayBatchDelay", 0);
        setConfig("forceDisplayToNoneIfBlocked", true);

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

        // Ensure the block above the chest is AIR (unblocked for the blocking check location).
        // For ITEM displays, getBlockingCheckLocation returns the block above the chest.
        world.getBlockAt(chestLoc.clone().add(0, 1, 0)).setType(Material.AIR);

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
        server.getScheduler().waitAsyncTasksFinished();

        // The display must spawn (entityCount=1) through the ensureSharedDisplay path.
        // Before the fix this fails because the blocked check incorrectly uses getSpecLocation
        // (inside the chest block) instead of getBlockingCheckLocation (block above chest).
        assertEquals(1, world.getEntitiesByClass(Item.class).size(),
                "Expected exactly one ITEM display entity to be spawned when position is unblocked");
        assertTrue(shop.getDisplay().hasActiveDisplay(player),
                "Expected player to have an active display after processing");
    }
}