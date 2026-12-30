package com.theflood424k.shoprevanced.integration;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.event.PlayerCreateShopEvent;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Regression test for Bug A: a player with build-level trust in a GriefPrevention3D
 * (or GriefPrevention) claim can create a shop inside it, while an untrusted player
 * remains blocked.
 * <p>
 * GP3D's {@link Claim#hasExplicitPermission(Player, ClaimPermission)} (Player variant)
 * only iterates bracket-wrapped {@code [uuid]} identifiers, so plain UUID trusts added
 * via {@code /claim trust} are silently skipped. The fix switches the listener to the
 * {@link Claim#hasExplicitPermission(UUID, ClaimPermission)} UUID variant (direct
 * normalized-key map lookup) plus an explicit claim-owner check.
 */
@Tag("integration")
public class GriefPreventionHookListenerTest extends BaseMockBukkitTest {

    @AfterEach
    void resetGriefPreventionStatics() throws Exception {
        // Clear the static GP instance so it cannot leak into other test classes.
        Field instanceField = GriefPrevention.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    private void installMockGP(UUID claimOwnerUUID, boolean playerTrusted) throws Exception {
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
        // Player variant (buggy): only bracket-wrapped [uuid] trusts are seen, so it
        // always denies a plain-UUID trust regardless of configuration.
        when(claimMock.hasExplicitPermission(any(Player.class), eq(ClaimPermission.Build)))
                .thenReturn(false);
        // UUID variant (fixed): direct normalized-key map lookup, sees plain UUID trusts.
        when(claimMock.hasExplicitPermission(any(UUID.class), eq(ClaimPermission.Build)))
                .thenReturn(playerTrusted);
    }

    private AbstractShop shopAt(Location signLoc) {
        AbstractShop shop = Mockito.mock(AbstractShop.class);
        when(shop.getSignLocation()).thenReturn(signLoc);
        return shop;
    }

    private GriefPreventionHookListener registerListener() {
        GriefPreventionHookListener listener = new GriefPreventionHookListener(getPlugin());
        getServer().getPluginManager().registerEvents(listener, getPlugin());
        return listener;
    }

    private Player playerWith(UUID uuid) {
        Player player = Mockito.mock(Player.class);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.isOp()).thenReturn(false);
        return player;
    }

    @Test
    void trustedPlayerCanCreateShopOnClaim() throws Exception {
        ShopRevanced plugin = getPlugin();
        assertTrue(plugin.isGriefPreventionIntegrationEnabled(), "GP integration should be enabled by default");

        World world = getServer().addSimpleWorld("world");
        Location signLoc = new Location(world, 10, 64, 10);
        UUID claimOwnerUUID = UUID.randomUUID();
        UUID trustedUUID = UUID.randomUUID();

        installMockGP(claimOwnerUUID, true);
        registerListener();

        Player trustedPlayer = playerWith(trustedUUID);
        AbstractShop shop = shopAt(signLoc);
        PlayerCreateShopEvent event = new PlayerCreateShopEvent(trustedPlayer, shop);
        getServer().getPluginManager().callEvent(event);

        assertFalse(event.isCancelled(), "A build-trusted player should be able to create a shop in the claim");
    }

    @Test
    void untrustedPlayerCannotCreateShopOnClaim() throws Exception {
        World world = getServer().addSimpleWorld("world");
        Location signLoc = new Location(world, 11, 64, 11);
        UUID claimOwnerUUID = UUID.randomUUID();
        UUID untrustedUUID = UUID.randomUUID();

        installMockGP(claimOwnerUUID, false);
        registerListener();

        Player untrustedPlayer = playerWith(untrustedUUID);
        AbstractShop shop = shopAt(signLoc);
        PlayerCreateShopEvent event = new PlayerCreateShopEvent(untrustedPlayer, shop);
        getServer().getPluginManager().callEvent(event);

        assertTrue(event.isCancelled(), "An untrusted player should be blocked from creating a shop in the claim");
    }

    @Test
    void claimOwnerCanCreateShopOnOwnClaim() throws Exception {
        World world = getServer().addSimpleWorld("world");
        Location signLoc = new Location(world, 12, 64, 12);
        UUID ownerUUID = UUID.randomUUID();

        installMockGP(ownerUUID, false);
        registerListener();

        Player ownerPlayer = playerWith(ownerUUID);
        AbstractShop shop = shopAt(signLoc);
        PlayerCreateShopEvent event = new PlayerCreateShopEvent(ownerPlayer, shop);
        getServer().getPluginManager().callEvent(event);

        assertFalse(event.isCancelled(), "The claim owner should be able to create a shop in their own claim");
    }
}
