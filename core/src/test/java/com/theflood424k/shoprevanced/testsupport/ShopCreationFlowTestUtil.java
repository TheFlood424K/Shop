package com.theflood424k.shoprevanced.testsupport;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Assertions;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * Test helper for driving the real chest-based ShopRevanced creation flow (PlayerInteractEvent + chat steps).
 * <p>
 * This intentionally mirrors {@code ShopCreationChestTest} but is configurable (e.g., creator can be non-op).
 */
public final class ShopCreationFlowTestUtil {

    private ShopCreationFlowTestUtil() {}

    public static AbstractShop createShopViaChestFlow(
            ServerMock server,
            ShopRevanced plugin,
            PlayerMock player,
            World world,
            Location chestLoc,
            ItemStack itemInHand,
            String shopTypeChat,
            int amountChat,
            String priceChat,
            boolean creatorIsOp
    ) {
        player.setOp(creatorIsOp);

        // Allow everyone to create by default (tests can override this before calling)
        BaseMockBukkitTest.setConfig("allowCreateMethodChest", true);

        // Place chest with free space to the NORTH for sign placement
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);
        world.getBlockAt(chestLoc.clone().add(0, 0, -1)).setType(Material.AIR);
        BaseMockBukkitTest.stubCalculateBlockFaceForSign(BlockFace.NORTH);

        // Start creation by sneaking and left-clicking the chest with an item in hand
        player.setSneaking(true);
        player.getInventory().setItemInMainHand(itemInHand);
        PlayerInteractEvent startCreate = new PlayerInteractEvent(
                player,
                Action.LEFT_CLICK_BLOCK,
                itemInHand,
                chestBlock,
                BlockFace.NORTH,
                EquipmentSlot.HAND
        );
        server.getPluginManager().callEvent(startCreate);
        server.getScheduler().performTicks(20);
        // Drain initial prompts (these calls also tick as needed inside waitForNextMessage)
        BaseMockBukkitTest.waitForNextMessage(player);
        BaseMockBukkitTest.waitForNextMessage(player);

        // Step 1: Type (chat handler runs via executeAsyncEvent().get(), so it's safe to send sequentially)
        BaseMockBukkitTest.sendChatMessage(player, shopTypeChat);
        BaseMockBukkitTest.waitForNextMessage(player);

        // Step 2: Amount
        BaseMockBukkitTest.sendChatMessage(player, String.valueOf(amountChat));
        BaseMockBukkitTest.waitForNextMessage(player);

        // Step 3: Price
        BaseMockBukkitTest.sendChatMessage(player, priceChat);
        // Success/failure message often arrives after at least one tick due to scheduled creation task
        server.getScheduler().performTicks(2);

        // Wait for the Folia/Bukkit scheduled create+init pipeline to complete.
        // Important: the chat creation process is removed immediately after enqueueing the create task,
        // so we cannot use "process removed" as a completion signal.
        AbstractShop created = null;
        for (int i = 0; i < 200; i++) {
            server.getScheduler().performTicks(1);
            server.getScheduler().waitAsyncTasksFinished();
            created = plugin.getShopRevancedHandler().getShopByChest(chestBlock);
            if (created != null) {
                break;
            }
        }
        server.getScheduler().waitAsyncTasksFinished();
        return created;
    }

    /**
     * Convenience overload matching the legacy Location-based chest-flow signature.
     * <p>
     * The creator is treated as an op ({@code creatorIsOp = true}), matching the
     * behavior of the removed {@code ShopCreationChestTest.createShop} static helpers
     * (which called {@code player.setOp(true)} internally).
     */
    public static AbstractShop createShop(
            ServerMock server,
            ShopRevanced plugin,
            PlayerMock player,
            World world,
            Location chestLoc,
            ItemStack item,
            String type,
            int amount,
            String price
    ) {
        AbstractShop created = createShopViaChestFlow(server, plugin, player, world, chestLoc, item, type, amount, price, true);
        drainCreationResult(player);
        return created;
    }

    /**
     * Convenience overload matching the legacy int-based chest-flow signature.
     * <p>
     * The creator is treated as an op ({@code creatorIsOp = true}), matching the
     * behavior of the removed {@code ShopCreationChestTest.createShop} static helpers
     * (which called {@code player.setOp(true)} internally).
     */
    public static AbstractShop createShop(
            ServerMock server,
            ShopRevanced plugin,
            PlayerMock player,
            World world,
            int x,
            int y,
            int z,
            ItemStack item,
            String type,
            int amount,
            String price
    ) {
        return createShop(server, plugin, player, world, new Location(world, x, y, z), item, type, amount, price);
    }

    /**
     * Mirrors the legacy {@code ShopCreationChestTest.createShop} post-creation protocol:
     * drain the chat-queue leftovers (price prompt when queued, then the creation result)
     * and assert the shop was actually created so no stale creation messages leak into
     * the caller's assertions.
     */
    private static void drainCreationResult(PlayerMock player) {
        String next = BaseMockBukkitTest.waitForNextMessage(player);
        // The price prompt can still be queued (op players consume the admin dialog earlier
        // during the flow); drain it before asserting the creation result.
        if (next != null && next.contains("Enter in chat the price")) {
            next = BaseMockBukkitTest.waitForNextMessage(player);
        }
        Assertions.assertNotNull(next, "Player should be sent the shop creation result");
        Assertions.assertTrue(
                next.contains("You have created a shop"),
                "Expected shop creation success message, got: " + next
        );
        Assertions.assertEquals(
                null,
                player.nextMessage(),
                "Player should not have any more messages after shop creation"
        );
    }
}







