package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.config.ConfigManager;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.CurrencyType;
import com.theflood424k.shoprevanced.util.EconomyUtils;
import com.theflood424k.shoprevanced.util.ItemListType;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import com.theflood424k.shoprevanced.util.SkullConfigSanitizer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
class PlayerHeadItemSafetyTest extends BaseMockBukkitTest {

    private static final UUID OWNER = UUID.fromString("12345678-1234-1234-1234-000000000020");

    @Test
    void unresolvedItemCurrencyCannotMoveOrMasqueradeAsPlainHeads() {
        PlayerMock player = getServer().addPlayer();
        ItemStack plainCurrency = new ItemStack(Material.PLAYER_HEAD);
        setPluginField("currencyType", CurrencyType.ITEM);
        setPluginField("itemCurrency", plainCurrency);
        setPluginField("itemCurrencyHeadOwner", OWNER);
        player.getInventory().addItem(new ItemStack(Material.PLAYER_HEAD, 10),
                new ItemStack(Material.EMERALD, 4));
        ItemStack[] before = Arrays.stream(player.getInventory().getContents())
                .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);

        assertNull(getPlugin().getResolvedItemCurrency());
        assertEquals(0, EconomyUtils.getFunds(player, player.getInventory()));
        assertFalse(EconomyUtils.hasSufficientFunds(player, player.getInventory(), 1));
        assertFalse(EconomyUtils.canAcceptFunds(player, player.getInventory(), 1));
        assertFalse(EconomyUtils.removeFunds(player, player.getInventory(), 1));
        assertFalse(EconomyUtils.addFunds(player, player.getInventory(), 1));
        assertArrayEquals(before, player.getInventory().getContents());

        PlayerHeadCache.seedFromFile(OWNER, "Alex", "resolved-currency-texture");
        ItemStack resolved = getPlugin().getResolvedItemCurrency();
        assertNotNull(resolved);
        assertNotSame(plainCurrency, resolved);
        resolved.setAmount(10);
        player.getInventory().clear();
        player.getInventory().addItem(resolved);

        assertEquals(10, EconomyUtils.getFunds(player, player.getInventory()));
        assertTrue(EconomyUtils.hasSufficientFunds(player, player.getInventory(), 10));
        assertTrue(EconomyUtils.canAcceptFunds(player, player.getInventory(), 2));
        assertTrue(EconomyUtils.removeFunds(player, player.getInventory(), 3));
        assertEquals(7, EconomyUtils.getFunds(player, player.getInventory()));
        assertTrue(EconomyUtils.addFunds(player, player.getInventory(), 2));
        assertEquals(9, EconomyUtils.getFunds(player, player.getInventory()));
    }

    @Test
    void runtimeItemCurrencyDetachesIncompleteProfileAndPersistsOwner() {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(OWNER, null));
        head.setItemMeta(meta);

        getPlugin().setItemCurrency(head);

        assertEquals(OWNER, getPlugin().getItemCurrencyHeadOwner());
        assertNull(((SkullMeta) getPlugin().getItemCurrency().getItemMeta()).getPlayerProfile());
        SkullConfigSanitizer.SanitizedYaml saved = SkullConfigSanitizer.load(
                new File(getPlugin().getDataFolder(), "Data/itemCurrency.yml"));
        assertTrue(saved.loadSucceeded());
        assertEquals(OWNER.toString(), saved.config().getString("itemHeadOwner"));

        PlayerHeadCache.seedFromFile(OWNER, "Alex", "runtime-currency-texture");
        ItemStack resolved = getPlugin().getResolvedItemCurrency();
        assertNotNull(resolved);
        assertNotNull(((SkullMeta) resolved.getItemMeta()).getPlayerProfile());
        assertTrue(((SkullMeta) resolved.getItemMeta()).getPlayerProfile().hasTextures());
    }

    @Test
    void configManagerRuntimeCurrencyAlsoDetachesAndPersistsOwner() {
        ItemStack head = incompleteHead(OWNER);
        ConfigManager manager = new ConfigManager(getPlugin());

        manager.setItemCurrency(head);

        assertEquals(OWNER, manager.getItemCurrencyHeadOwner());
        assertNull(((SkullMeta) manager.getItemCurrency().getItemMeta()).getPlayerProfile());
        SkullConfigSanitizer.SanitizedYaml saved = SkullConfigSanitizer.load(
                new File(getPlugin().getDataFolder(), "Data/itemCurrency.yml"));
        assertTrue(saved.loadSucceeded());
        assertEquals(OWNER.toString(), saved.config().getString("itemHeadOwner"));
    }

    @Test
    void unresolvedRuntimeGambleHeadsPreserveFacadeAndManagerValues() throws Exception {
        ItemStack facadeOriginal = new ItemStack(Material.DIAMOND);
        setPluginField("gambleDisplayItem", facadeOriginal);
        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();
        ItemStack managerOriginal = manager.getGambleDisplayItem().clone();
        File gambleFile = new File(getPlugin().getDataFolder(), "Data/gambleDisplayItem.yml");
        String originalYaml = Files.readString(gambleFile.toPath());
        ItemStack unresolved = incompleteHead(OWNER);

        getPlugin().setGambleDisplayItem(unresolved);
        manager.setGambleDisplayItem(unresolved);

        assertEquals(facadeOriginal, getPlugin().getGambleDisplayItem());
        assertEquals(managerOriginal, manager.getGambleDisplayItem());
        assertNotNull(((SkullMeta) unresolved.getItemMeta()).getPlayerProfile(),
                "Rejected input must not be modified as a side effect");
        assertEquals(originalYaml, Files.readString(gambleFile.toPath()));
    }

    @Test
    void nameOnlyRuntimeCurrencyCannotReplaceEitherCurrentValue() {
        ItemStack facadeOriginal = new ItemStack(Material.EMERALD);
        setPluginField("itemCurrency", facadeOriginal);
        setPluginField("itemCurrencyHeadOwner", OWNER);
        ConfigManager manager = new ConfigManager(getPlugin());
        ItemStack managerOriginal = new ItemStack(Material.GOLD_INGOT);
        manager.setItemCurrency(managerOriginal);
        ItemStack nameOnly = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) nameOnly.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(null, "Alex"));
        nameOnly.setItemMeta(meta);

        assertThrows(IllegalArgumentException.class, () -> getPlugin().setItemCurrency(nameOnly));
        assertThrows(IllegalArgumentException.class, () -> manager.setItemCurrency(nameOnly));

        assertEquals(facadeOriginal, getPlugin().getItemCurrency());
        assertEquals(OWNER, getPlugin().getItemCurrencyHeadOwner());
        assertEquals(managerOriginal, manager.getItemCurrency());
        assertNull(manager.getItemCurrencyHeadOwner());
    }

    @Test
    void legacyNbtProfileSurvivesConfigMigrationBeforeMainReload() throws Exception {
        File config = new File(getPlugin().getDataFolder(), "config.yml");
        assertTrue(config.getParentFile().mkdirs() || config.getParentFile().isDirectory());
        String defaults;
        try (var resource = getPlugin().getResource("config.yml")) {
            defaults = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        defaults = defaults.replace("offlinePurchaseNotifications:", "removedOfflinePurchaseNotifications:")
                .replace("type: \"FILE\"", "type: \"OFF\"");
        Files.writeString(config.toPath(), defaults + "\ncurrencyHead:\n"
                + "  ==: org.bukkit.inventory.ItemStack\n  v: 3955\n  type: PLAYER_HEAD\n"
                + "  meta:\n    ==: ItemMeta\n    meta-type: SKULL\n    skull-owner:\n"
                + "      ==: PlayerProfile\n      Id: '[I;-940982597,-1981660917,-1797831442,692841550]'\n");

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();

        assertEquals("FILE", manager.getConfig().getString("logging.type"));
        assertNotNull(manager.getConfig().getItemStack("currencyHead"));
        assertNull(((SkullMeta) manager.getConfig().getItemStack("currencyHead").getItemMeta())
                .getPlayerProfile());
    }

    @Test
    void persistedCurrencyOwnerIsRestoredWithoutAttachingIncompleteProfile() throws Exception {
        File file = writePlainHeadCurrency(OWNER.toString());

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();

        assertTrue(file.isFile());
        assertEquals(OWNER, manager.getItemCurrencyHeadOwner());
        assertNotNull(manager.getItemCurrency());
        SkullMeta meta = (SkullMeta) manager.getItemCurrency().getItemMeta();
        assertNull(meta.getPlayerProfile());
    }

    @Test
    void invalidPersistedCurrencyOwnerDisablesOnlyItemCurrency() throws Exception {
        writePlainHeadCurrency("not-a-uuid");

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();

        assertNull(manager.getItemCurrency());
        assertNotNull(manager.getGambleDisplayItem(), "Other configuration must still finish loading");
    }

    @Test
    void malformedCurrencyDisablesOnlyItemCurrency() throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        Files.writeString(new File(data, "itemCurrency.yml").toPath(), "item: [unterminated\n");

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();

        assertNull(manager.getItemCurrency());
        assertNull(manager.getItemCurrencyHeadOwner());
        assertNotNull(manager.getGambleDisplayItem(), "A currency failure must not skip later configuration");
    }

    @Test
    void unsafeItemListFailsClosedAndIsNeverRewritten() throws Exception {
        ItemStack incomplete = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) incomplete.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(OWNER, null));
        incomplete.setItemMeta(meta);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("0", incomplete);
        File file = new File(getPlugin().getDataFolder(), "itemList.yml");
        yaml.save(file);
        String original = Files.readString(file.toPath());
        setPluginField("itemListType", ItemListType.ALLOW_LIST);

        getPlugin().getShopRevancedHandler().initItemList();

        assertFalse(getPlugin().getShopRevancedHandler().passesItemListCheck(new ItemStack(Material.DIRT)));
        setPluginField("itemListType", ItemListType.DENY_LIST);
        assertFalse(getPlugin().getShopRevancedHandler().passesItemListCheck(new ItemStack(Material.DIAMOND)));
        PlayerMock player = getServer().addPlayer();
        player.getInventory().addItem(new ItemStack(Material.DIRT));
        getPlugin().getShopRevancedHandler().addInventoryToItemList(player.getInventory());
        getPlugin().getShopRevancedHandler().saveItemList();
        assertEquals(original, Files.readString(file.toPath()));
    }

    private static ItemStack incompleteHead(UUID owner) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(owner, null));
        head.setItemMeta(meta);
        return head;
    }

    private File writePlainHeadCurrency(String owner) throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File file = new File(data, "itemCurrency.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("item", new ItemStack(Material.PLAYER_HEAD));
        yaml.set("itemHeadOwner", owner);
        yaml.save(file);
        return file;
    }
}
