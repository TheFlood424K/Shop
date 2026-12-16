package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PlayerHeadCacheTest extends BaseMockBukkitTest {

    private static final UUID OWNER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final UUID BEDROCK = UUID.fromString("00000000-0000-0000-0009-000000000001");

    @Test
    void nullAndBedrockOwnersNeverFetchOrInvokeCallbacks() {
        AtomicInteger fetches = new AtomicInteger();
        AtomicInteger callbacks = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.of(new PlayerHeadCache.CachedHead("unexpected", "texture"));
        });

        PlayerHeadCache.requestResolution(null, callbacks::incrementAndGet);
        PlayerHeadCache.requestResolution(BEDROCK, callbacks::incrementAndGet);

        assertTrue(PlayerHeadCache.resolveNow(null).isEmpty());
        assertTrue(PlayerHeadCache.resolveNow(BEDROCK).isEmpty());
        assertFalse(PlayerHeadCache.attachCompleteProfile(new ItemStack(Material.PLAYER_HEAD), BEDROCK));
        assertEquals(0, fetches.get());
        assertEquals(0, callbacks.get());
    }

    @Test
    void failedLookupIsBackedOff() {
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });

        assertTrue(PlayerHeadCache.resolveNow(OWNER).isEmpty());
        assertTrue(PlayerHeadCache.resolveNow(OWNER).isEmpty());
        assertEquals(1, fetches.get(), "A failure must suppress immediate retries");
    }

    @Test
    void concurrentRequestsShareOneFetchAndNotifyEveryCallback() throws Exception {
        AtomicInteger fetches = new AtomicInteger();
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        CountDownLatch callbacks = new CountDownLatch(2);
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            fetchStarted.countDown();
            try {
                if (!releaseFetch.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Timed out waiting to release profile fetch");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return Optional.of(new PlayerHeadCache.CachedHead("Alex", "shared-texture"));
        });

        PlayerHeadCache.requestResolution(OWNER, callbacks::countDown);
        getServer().getScheduler().performTicks(1);
        try {
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS), "The first fetch did not start");
            PlayerHeadCache.requestResolution(OWNER, callbacks::countDown);
        } finally {
            releaseFetch.countDown();
        }

        assertTrue(callbacks.await(5, TimeUnit.SECONDS), "Both callers should receive the shared result");
        assertEquals(1, fetches.get());
        assertTrue(PlayerHeadCache.hasCompleteProfile(OWNER));
    }

    @Test
    void profilePrimedDuringFetchStillCompletesCallbacks() throws Exception {
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        CountDownLatch callback = new CountDownLatch(1);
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
            return Optional.empty();
        });

        PlayerHeadCache.requestResolution(OWNER, callback::countDown);
        getServer().getScheduler().performTicks(1);
        try {
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));
            PlayerHeadCache.seedFromFile(OWNER, "Primed", "primed-texture");
        } finally {
            releaseFetch.countDown();
        }

        assertTrue(callback.await(5, TimeUnit.SECONDS), "A concurrently primed profile must not be reported as a failure");
        assertTrue(PlayerHeadCache.hasCompleteProfile(OWNER));
    }

    @Test
    void alreadyCompleteMatchingProfileIsResolvedWithoutCacheEntry() {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        PlayerProfile profile = Bukkit.createProfile(OWNER, "Alex");
        profile.setProperty(new ProfileProperty("textures", "already-complete"));
        meta.setPlayerProfile(profile);
        head.setItemMeta(meta);

        assertFalse(PlayerHeadCache.hasCompleteProfile(OWNER));
        assertTrue(PlayerHeadCache.attachCompleteProfile(head, OWNER));
        assertEquals("already-complete", ((SkullMeta) head.getItemMeta()).getPlayerProfile()
                .getProperties().stream().filter(property -> "textures".equals(property.getName()))
                .findFirst().orElseThrow().getValue());
    }

    @Test
    void runtimeNormalizationRejectsNameOnlyProfileWithoutMutatingHead() {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(null, "Alex"));
        head.setItemMeta(meta);
        ItemStack original = head.clone();

        assertThrows(IllegalArgumentException.class, () -> PlayerHeadCache.normalizeRuntimeHead(head));
        assertEquals(original, head);
    }

    @Test
    void cachedProfileNotifiesImmediatelyAndAttachesCompleteTextures() {
        AtomicInteger fetches = new AtomicInteger();
        AtomicInteger callbacks = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });
        PlayerHeadCache.seedFromFile(OWNER, "Alex", "cached-texture");

        PlayerHeadCache.requestResolution(OWNER, callbacks::incrementAndGet);
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        assertTrue(PlayerHeadCache.attachCompleteProfile(head, OWNER));

        SkullMeta meta = (SkullMeta) head.getItemMeta();
        PlayerProfile profile = meta.getPlayerProfile();
        assertNotNull(profile);
        assertEquals(OWNER, profile.getId());
        assertTrue(profile.hasTextures());
        assertTrue(profile.getProperties().stream().anyMatch(property ->
                "textures".equals(property.getName()) && "cached-texture".equals(property.getValue())));
        assertEquals(1, callbacks.get());
        assertEquals(0, fetches.get());
    }
}
