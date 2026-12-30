package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.gui.ListShopsWindow;
import com.theflood424k.shoprevanced.gui.ShopGuiWindow;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
class PlayerHeadGuiRefreshTest extends BaseMockBukkitTest {

    private static final UUID OWNER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-000000000001");

    @Test
    void resolvedProfileReplacesOriginalVisibleIcon() throws Exception {
        PlayerMock viewer = getServer().addPlayer();
        TestWindow window = new TestWindow(viewer.getUniqueId());
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetchStarted.countDown();
            try {
                if (!releaseFetch.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting to release profile fetch");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return Optional.of(new PlayerHeadCache.CachedHead("Alex", "gui-texture"));
        });

        window.place(new ItemStack(Material.PLAYER_HEAD), OWNER);
        getServer().getScheduler().performTicks(1);
        try {
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));
        } finally {
            releaseFetch.countDown();
        }
        getServer().getScheduler().waitAsyncTasksFinished();
        getServer().getScheduler().performTicks(3);

        SkullMeta meta = (SkullMeta) window.getInventory().getItem(9).getItemMeta();
        assertNotNull(meta.getPlayerProfile());
        assertTrue(meta.getPlayerProfile().hasTextures());
    }

    @Test
    void changedSlotIsNotOverwrittenWhenResolutionCompletes() throws Exception {
        PlayerMock viewer = getServer().addPlayer();
        TestWindow window = new TestWindow(viewer.getUniqueId());
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetchStarted.countDown();
            try {
                releaseFetch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Optional.of(new PlayerHeadCache.CachedHead("Alex", "late-texture"));
        });

        window.place(new ItemStack(Material.PLAYER_HEAD), OWNER);
        getServer().getScheduler().performTicks(1);
        try {
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));
            window.getInventory().setItem(9, new ItemStack(Material.STONE));
        } finally {
            releaseFetch.countDown();
        }
        getServer().getScheduler().waitAsyncTasksFinished();
        getServer().getScheduler().performTicks(3);

        assertEquals(Material.STONE, window.getInventory().getItem(9).getType());
    }

    @Test
    void staleCallbackCannotOverwriteEqualGenericHeadForDifferentOwner() throws Exception {
        PlayerMock viewer = getServer().addPlayer();
        TestWindow window = new TestWindow(viewer.getUniqueId());
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        Set<UUID> requested = ConcurrentHashMap.newKeySet();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            requested.add(uuid);
            fetchStarted.countDown();
            try {
                if (!releaseFetch.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting to release profile fetch");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return Optional.of(new PlayerHeadCache.CachedHead("Alex", "stale-texture"));
        });

        window.place(new ItemStack(Material.PLAYER_HEAD), OWNER);
        getServer().getScheduler().performTicks(1);
        try {
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));
            window.resetBody();
            window.place(new ItemStack(Material.PLAYER_HEAD), BEDROCK);
        } finally {
            releaseFetch.countDown();
        }
        getServer().getScheduler().waitAsyncTasksFinished();
        getServer().getScheduler().performTicks(3);

        SkullMeta meta = (SkullMeta) window.getInventory().getItem(9).getItemMeta();
        assertNull(meta.getPlayerProfile(), "Owner A's late result must not replace owner B's equal generic icon");
        assertEquals(Set.of(OWNER), requested, "The Bedrock replacement must not trigger a lookup");
    }

    @Test
    void onlyFirstPageOfTradedHeadsStartsResolution() throws Exception {
        PlayerMock viewer = getServer().addPlayer();
        World world = getServer().addSimpleWorld("world");
        Set<UUID> requested = ConcurrentHashMap.newKeySet();
        CountDownLatch visibleResolutionsStarted = new CountDownLatch(36);
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            requested.add(uuid);
            visibleResolutionsStarted.countDown();
            return Optional.empty();
        });
        Set<UUID> owners = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < 37; i++) {
            UUID owner = new UUID(0x1234567812341234L, 0x1234123412340000L + i);
            owners.add(owner);
            AbstractShop shop = AbstractShop.create(new Location(world, 2000 + i, 65, 2000),
                    viewer.getUniqueId(), 1, 0, 1, false, ShopType.SELL, BlockFace.NORTH);
            shop.setItemStack(new ItemStack(Material.PLAYER_HEAD));
            shop.setPendingHeadOwner(owner);
            getPlugin().getShopRevancedHandler().addShop(shop);
        }

        new ListShopsWindow(viewer.getUniqueId());
        getServer().getScheduler().performTicks(1);
        assertTrue(visibleResolutionsStarted.await(5, TimeUnit.SECONDS),
                "All 36 visible body slots should start their lookups");
        getServer().getScheduler().waitAsyncTasksFinished();

        assertEquals(36, requested.size(), "Only the 36 visible body slots may initiate lookups");
        owners.removeAll(requested);
        assertEquals(1, owners.size(), "The off-page owner must remain unresolved");
    }

    private static final class TestWindow extends ShopGuiWindow {
        private TestWindow(UUID player) {
            super(player);
            this.page = Bukkit.createInventory(null, INV_SIZE, "Head refresh test");
        }

        private void place(ItemStack icon, UUID owner) {
            addIcon(icon, owner);
        }

        private void resetBody() {
            initInvContents();
        }

        @Override
        protected void initInvContents() {
            super.initInvContents();
            clearInvBody();
        }
    }
}
