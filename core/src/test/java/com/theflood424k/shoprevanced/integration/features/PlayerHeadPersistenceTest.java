package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.handler.ShopRevancedHandler;
import com.theflood424k.shoprevanced.handler.ShopSaveLoad;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
class PlayerHeadPersistenceTest extends BaseMockBukkitTest {

    @Test
    void pendingItemAndBarterOwnersSurviveSaveAndLoadWithoutLookup() {
        PlayerMock player = getServer().addPlayer();
        World world = getServer().addSimpleWorld("head-persistence");
        Location location = new Location(world, 1000, 65, 1000);
        UUID itemOwner = UUID.fromString("12345678-1234-1234-1234-000000000001");
        UUID barterOwner = UUID.fromString("12345678-1234-1234-1234-000000000002");
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });

        Block signBlock = world.getBlockAt(location);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) signBlock.getBlockData();
        signData.setFacing(BlockFace.NORTH);
        world.setBlockData(location, signData);
        signBlock.getRelative(BlockFace.SOUTH).setType(Material.CHEST);

        AbstractShop shop = AbstractShop.create(location, player.getUniqueId(), 2, 0, 1,
                false, ShopType.BARTER, BlockFace.NORTH);
        shop.setItemStack(incompleteHead(itemOwner));
        shop.setSecondaryItemStack(incompleteHead(barterOwner));
        assertTrue(shop.load());
        getPlugin().getShopRevancedHandler().addShop(shop);

        assertEquals(1, getPlugin().getShopRevancedHandler().saveShops(player.getUniqueId(), true));
        getPlugin().getShopRevancedHandler().removeShop(shop, false);
        assertNull(getPlugin().getShopRevancedHandler().getShop(location));

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
        assertNotNull(loaded, "The unloaded shop should be registered without requiring its chunks");
        assertEquals(itemOwner, loaded.getPendingHeadOwner());
        assertEquals(barterOwner, loaded.getPendingBarterHeadOwner());
        assertEquals(Material.PLAYER_HEAD, loaded.getItemStack().getType());
        assertEquals(Material.PLAYER_HEAD, loaded.getSecondaryItemStack().getType());
        assertNull(((org.bukkit.inventory.meta.SkullMeta) loaded.getItemStack().getItemMeta()).getPlayerProfile());
        assertNull(((org.bukkit.inventory.meta.SkullMeta) loaded.getSecondaryItemStack().getItemMeta()).getPlayerProfile());
        assertEquals(0, fetches.get(), "Runtime setters and persistence must not eagerly resolve either owner");
    }

    @Test
    void malformedLegacyShopIsNeitherConvertedNorResaved() throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, "broken.yml");
        String original = "shopOwner: broken\nshops: [unterminated\n";
        Files.writeString(source.toPath(), original);
        getServer().addSimpleWorld("legacy-world");
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000003");
        File legacy = new File(data, "legacy(" + owner + ").yml");
        Files.writeString(legacy.toPath(), """
                shops:
                  legacy(%s):
                    '1':
                      location: legacy-world,1200,65,1200
                      facing: NORTH
                      price: 1.0
                      amount: 1
                      type: sell
                      item:
                        ==: org.bukkit.inventory.ItemStack
                        type: DIRT
                """.formatted(owner));

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        assertEquals(original, Files.readString(source.toPath()));
        assertTrue(legacy.exists(), "A different malformed file must not delete a valid legacy source");
        assertFalse(new File(getPlugin().getDataFolder(), "shops.yml").exists());
    }

    @Test
    void nameOnlyLegacyHeadRetainsSourceAndSkipsShop() throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        getServer().addSimpleWorld("legacy-world");
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000005");
        File legacy = new File(data, "legacy(" + owner + ").yml");
        Files.writeString(legacy.toPath(), """
                shops:
                  legacy(%s):
                    '1':
                      location: legacy-world,1220,65,1220
                      facing: NORTH
                      price: 1.0
                      amount: 1
                      type: sell
                      item:
                        ==: org.bukkit.inventory.ItemStack
                        v: 4671
                        type: PLAYER_HEAD
                        amount: 1
                        meta:
                          ==: ItemMeta
                          meta-type: SKULL
                          skull-owner: Alex
                """.formatted(owner));
        String original = Files.readString(legacy.toPath());

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        assertEquals(original, Files.readString(legacy.toPath()));
        assertFalse(new File(data, owner + ".yml").exists());
        assertNull(getPlugin().getShopRevancedHandler().getShop(
                new Location(getServer().getWorld("legacy-world"), 1220, 65, 1220)));
    }

    @Test
    void failedConvertedSaveRetainsLegacySource() throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        getServer().addSimpleWorld("legacy-world");
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000004");
        File legacy = new File(data, "legacy(" + owner + ").yml");
        Files.writeString(legacy.toPath(), """
                shops:
                  legacy(%s):
                    '1':
                      location: legacy-world,1210,65,1210
                      facing: NORTH
                      price: 1.0
                      amount: 1
                      type: sell
                      item:
                        ==: org.bukkit.inventory.ItemStack
                        v: 4671
                        type: PLAYER_HEAD
                        amount: 1
                        meta:
                          ==: ItemMeta
                          meta-type: SKULL
                          skull-owner:
                            ==: PlayerProfile
                            uniqueId: %s
                """.formatted(owner, owner));
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });
        ShopRevancedHandler handler = getPlugin().getShopRevancedHandler();
        Field saveLoadField = ShopRevancedHandler.class.getDeclaredField("saveLoad");
        saveLoadField.setAccessible(true);
        ShopSaveLoad saveLoad = Mockito.spy((ShopSaveLoad) saveLoadField.get(handler));
        Mockito.doReturn(-2).when(saveLoad).saveShops(owner, true);
        saveLoadField.set(handler, saveLoad);

        handler.loadShops();
        getServer().getScheduler().performTicks(5);

        assertTrue(legacy.exists(), "A failed converted save must retain its legacy source");
        assertFalse(new File(data, owner + ".yml").exists());
        AbstractShop loaded = handler.getShop(new Location(getServer().getWorld("legacy-world"), 1210, 65, 1210));
        assertNotNull(loaded);
        assertEquals(owner, loaded.getPendingHeadOwner());
        assertEquals(0, fetches.get(), "Legacy conversion must not resolve an incomplete head");
    }

    @Test
    void nestedUnresolvedHeadRejectsShopWithoutRewritingSource() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000006");
        World world = getServer().addSimpleWorld("nested-head-world");
        Location location = new Location(world, 2300, 65, 2300);
        ItemStack bundle = new ItemStack(Material.BUNDLE);
        org.bukkit.inventory.meta.BundleMeta meta = (org.bukkit.inventory.meta.BundleMeta) bundle.getItemMeta();
        meta.addItem(incompleteHead(owner));
        bundle.setItemMeta(meta);

        File source = writeShop(owner, "1", location, 1.0, bundle);
        String original = Files.readString(source.toPath());

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);
        getPlugin().getShopRevancedHandler().saveShops(owner, true);

        assertNull(getPlugin().getShopRevancedHandler().getShop(location));
        assertEquals(original, Files.readString(source.toPath()));
    }

    @Test
    void laterInvalidEntryPreventsEveryShopInFileFromRegistering() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000007");
        World world = getServer().addSimpleWorld("atomic-load-world");
        Location validLocation = new Location(world, 2400, 65, 2400);
        Location invalidLocation = new Location(world, 2500, 65, 2500);
        File source = writeShop(owner, "1", validLocation, 1.0, new ItemStack(Material.DIRT));
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(source);
        String prefix = "shops." + owner + ".2.";
        yaml.set(prefix + "location", locationString(invalidLocation));
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", "not-a-number");
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "sell");
        yaml.set(prefix + "item", new ItemStack(Material.STONE));
        yaml.save(source);
        String original = Files.readString(source.toPath());

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);
        getPlugin().getShopRevancedHandler().saveShops(owner, true);

        assertNull(getPlugin().getShopRevancedHandler().getShop(validLocation));
        assertNull(getPlugin().getShopRevancedHandler().getShop(invalidLocation));
        assertEquals(original, Files.readString(source.toPath()));
    }

    @Test
    void nameOnlyRuntimeHeadCannotReplaceExistingShopItem() {
        PlayerMock player = getServer().addPlayer();
        World world = getServer().addSimpleWorld("world");
        AbstractShop shop = AbstractShop.create(new Location(world, 1100, 65, 1100), player.getUniqueId(),
                2, 0, 1, false, ShopType.SELL, BlockFace.NORTH);
        ItemStack original = new ItemStack(Material.DIRT);
        shop.setItemStack(original);
        ItemStack nameOnly = new ItemStack(Material.PLAYER_HEAD);
        org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) nameOnly.getItemMeta();
        meta.setPlayerProfile(org.bukkit.Bukkit.createProfile(null, "Alex"));
        nameOnly.setItemMeta(meta);

        assertThrows(IllegalArgumentException.class, () -> shop.setItemStack(nameOnly));
        assertEquals(original, shop.getItemStack());
        assertNull(shop.getPendingHeadOwner());
    }

    @Test
    void replacingItemsClearsStalePendingOwners() {
        PlayerMock player = getServer().addPlayer();
        World world = getServer().addSimpleWorld("world");
        AbstractShop shop = AbstractShop.create(new Location(world, 1100, 65, 1100), player.getUniqueId(),
                2, 0, 1, false, ShopType.BARTER, BlockFace.NORTH);
        shop.setItemStack(new ItemStack(Material.PLAYER_HEAD));
        shop.setSecondaryItemStack(new ItemStack(Material.PLAYER_HEAD));
        shop.setPendingHeadOwner(UUID.randomUUID());
        shop.setPendingBarterHeadOwner(UUID.randomUUID());

        shop.setItemStack(new ItemStack(Material.DIRT));
        shop.setSecondaryItemStack(new ItemStack(Material.STONE));

        assertNull(shop.getPendingHeadOwner());
        assertNull(shop.getPendingBarterHeadOwner());
    }

    private File writeShop(UUID owner, String number, Location location, double price, ItemStack item) throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, owner + ".yml");
        YamlConfiguration yaml = source.isFile() ? YamlConfiguration.loadConfiguration(source) : new YamlConfiguration();
        String prefix = "shops." + owner + "." + number + ".";
        yaml.set(prefix + "location", locationString(location));
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", price);
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "sell");
        yaml.set(prefix + "item", item);
        yaml.save(source);
        return source;
    }

    private static String locationString(Location location) {
        return location.getWorld().getName() + "," + location.getBlockX() + ","
                + location.getBlockY() + "," + location.getBlockZ();
    }

    private static ItemStack incompleteHead(UUID owner) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(org.bukkit.Bukkit.createProfile(owner, null));
        head.setItemMeta(meta);
        return head;
    }
}
