package com.theflood424k.shoprevanced.integration.features;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.theflood424k.shoprevanced.config.ConfigManager;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.ConfigUpdater;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import com.theflood424k.shoprevanced.util.SkullConfigSanitizer;
import com.theflood424k.shoprevanced.util.UtilMethods;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.io.BukkitObjectOutputStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
class PlayerHeadSerializationSafetyTest extends BaseMockBukkitTest {

    @TempDir
    Path tempDir;

    @Test
    void bundledTexturedHeadDeserializesWithoutProfileFetch() throws Exception {
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });

        try (InputStreamReader reader = new InputStreamReader(
                getPlugin().getResource("GAMBLE_DISPLAY.yml"), StandardCharsets.UTF_8)) {
            SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.loadFromBukkit(reader);
            assertTrue(result.loadSucceeded());
            ItemStack head = result.config().getItemStack("GAMBLE_DISPLAY");
            assertNotNull(head, () -> "Deserialized value: " + result.config().get("GAMBLE_DISPLAY")
                    + "\n" + result.config().saveToString());
            assertEquals("Random Item!", PlainTextComponentSerializer.plainText()
                    .serialize(head.getItemMeta().displayName()));
            PlayerProfile profile = ((SkullMeta) head.getItemMeta()).getPlayerProfile();
            assertNotNull(profile);
            assertTrue(profile.hasTextures());

            ItemStack copy = head.clone();
            copy.setItemMeta(head.getItemMeta());
        }
        assertEquals(0, fetches.get());
    }

    @Test
    void versionedTransactionYamlRoundTripsCompleteHeadWithoutLookup() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-123456789abc");
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });
        ItemStack head = new ItemStack(Material.PLAYER_HEAD, 96);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        PlayerProfile profile = Bukkit.createProfile(owner, "Alex");
        profile.setProperty(new ProfileProperty("textures", "transaction-texture"));
        meta.setPlayerProfile(profile);
        head.setItemMeta(meta);

        String encoded = UtilMethods.itemStackToBase64(head);
        ItemStack decoded = UtilMethods.itemStackFromBase64(encoded);

        assertEquals(64, decoded.getAmount(), "Transaction serialization retains its historical stack cap");
        PlayerProfile decodedProfile = ((SkullMeta) decoded.getItemMeta()).getPlayerProfile();
        assertNotNull(decodedProfile);
        assertTrue(decodedProfile.hasTextures());
        assertEquals(0, fetches.get());
    }

    @Test
    void versionedTransactionYamlStripsIncompleteHeadWithoutLookup() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-123456789abd");
        AtomicInteger fetches = new AtomicInteger();
        PlayerHeadCache.setProfileFetcherForTesting(uuid -> {
            fetches.incrementAndGet();
            return Optional.empty();
        });
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(owner, null));
        head.setItemMeta(meta);

        String encoded = UtilMethods.itemStackToBase64(head);
        IOException error = assertThrows(IOException.class, () -> UtilMethods.itemStackFromBase64(encoded));

        assertTrue(error.getMessage().contains("not resolved yet"));
        assertEquals(0, fetches.get(), "The failed asynchronous lookup is backed off, not repeated");
    }

    @Test
    void versionedTransactionYamlRestoresIncompleteHeadFromCache() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-123456789abe");
        ItemStack complete = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta completeMeta = (SkullMeta) complete.getItemMeta();
        PlayerProfile profile = Bukkit.createProfile(owner, "Alex");
        profile.setProperty(new ProfileProperty("textures", "cached-transaction-texture"));
        completeMeta.setPlayerProfile(profile);
        complete.setItemMeta(completeMeta);
        YamlConfiguration seed = new YamlConfiguration();
        seed.set("item", complete);
        assertTrue(SkullConfigSanitizer.parse(seed.saveToString()).loadSucceeded());
        assertTrue(PlayerHeadCache.hasCompleteProfile(owner));

        ItemStack incomplete = new ItemStack(Material.PLAYER_HEAD, 12);
        SkullMeta incompleteMeta = (SkullMeta) incomplete.getItemMeta();
        incompleteMeta.setPlayerProfile(Bukkit.createProfile(owner, null));
        incomplete.setItemMeta(incompleteMeta);

        ItemStack decoded = UtilMethods.itemStackFromBase64(UtilMethods.itemStackToBase64(incomplete));

        assertEquals(12, decoded.getAmount());
        PlayerProfile restored = ((SkullMeta) decoded.getItemMeta()).getPlayerProfile();
        assertNotNull(restored);
        assertEquals(owner, restored.getId());
        assertTrue(restored.getProperties().stream().anyMatch(property ->
                "textures".equals(property.getName())
                        && "cached-transaction-texture".equals(property.getValue())));
    }

    @Test
    void versionedTransactionYamlRejectsNestedIncompleteHead() {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-123456789abf");
        String yaml = "item:\n"
                + "  ==: org.bukkit.inventory.ItemStack\n"
                + "  v: 3955\n"
                + "  type: DIAMOND\n"
                + "contents:\n"
                + "  - ==: org.bukkit.inventory.ItemStack\n"
                + "    v: 3955\n"
                + "    type: PLAYER_HEAD\n"
                + "    meta:\n"
                + "      ==: ItemMeta\n"
                + "      meta-type: SKULL\n"
                + "      skull-owner:\n"
                + "        ==: PlayerProfile\n"
                + "        uniqueId: " + owner + "\n";
        String encoded = Base64.getEncoder().encodeToString(
                ("shop-yaml-v1\n" + yaml).getBytes(StandardCharsets.UTF_8));

        IOException error = assertThrows(IOException.class, () -> UtilMethods.itemStackFromBase64(encoded));
        assertTrue(error.getMessage().contains("nested unresolved player head"));
    }

    @Test
    void malformedExternalGambleYamlUsesBundledTexturedHead() throws Exception {
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        Files.writeString(new File(data, "gambleDisplayItem.yml").toPath(),
                "GAMBLE_DISPLAY: [unterminated\n");

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();
        ItemStack head = manager.getGambleDisplayItem();

        assertNotNull(head);
        assertEquals(Material.PLAYER_HEAD, head.getType());
        PlayerProfile profile = ((SkullMeta) head.getItemMeta()).getPlayerProfile();
        assertNotNull(profile);
        assertTrue(profile.hasTextures());
    }

    @Test
    void unresolvedExternalGambleHeadUsesBundledHeadWithoutRewritingSource() throws Exception {
        UUID owner = UUID.fromString("12345678-1234-1234-1234-000000000030");
        ItemStack incomplete = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) incomplete.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(owner, null));
        incomplete.setItemMeta(meta);
        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, "gambleDisplayItem.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("GAMBLE_DISPLAY", incomplete);
        yaml.save(source);
        String original = Files.readString(source.toPath());

        ConfigManager manager = new ConfigManager(getPlugin());
        manager.loadConfigs();
        manager.reloadConfig();
        ItemStack fallback = manager.getGambleDisplayItem();

        assertNotNull(fallback);
        PlayerProfile profile = ((SkullMeta) fallback.getItemMeta()).getPlayerProfile();
        assertNotNull(profile);
        assertTrue(profile.hasTextures());
        assertNotEquals(owner, profile.getId());
        assertEquals(original, Files.readString(source.toPath()));
    }

    @Test
    void legacyIncompleteSkullIsRejectedInsteadOfReplaced() throws Exception {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(UUID.randomUUID(), null));
        head.setItemMeta(meta);

        String encoded = legacyBase64(head);
        IOException error = assertThrows(IOException.class,
                () -> UtilMethods.itemStackFromBase64(encoded),
                () -> new String(Base64.getDecoder().decode(encoded), StandardCharsets.ISO_8859_1));
        assertTrue(error.getMessage().contains("require an explicit safe migration"));
    }

    @Test
    void legacyCompleteSkullIsQuarantinedRatherThanSubstringScanned() throws Exception {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD, 3);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), "Alex");
        profile.setProperty(new ProfileProperty("textures", "legacy-texture"));
        meta.setPlayerProfile(profile);
        head.setItemMeta(meta);

        IOException error = assertThrows(IOException.class,
                () -> UtilMethods.itemStackFromBase64(legacyBase64(head)));
        assertTrue(error.getMessage().contains("require an explicit safe migration"));
    }

    @Test
    void legacyNonSkullIsQuarantinedRatherThanSubstringScanned() throws Exception {
        ItemStack item = new ItemStack(Material.DIAMOND, 7);
        IOException error = assertThrows(IOException.class,
                () -> UtilMethods.itemStackFromBase64(legacyBase64(item)));
        assertTrue(error.getMessage().contains("require an explicit safe migration"));
    }

    private static String legacyBase64(ItemStack item) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (BukkitObjectOutputStream objects = new BukkitObjectOutputStream(output)) {
            objects.writeObject(item);
        }
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }

    @Test
    void configUpdaterDoesNotOverwriteUnresolvedHeadProfiles() throws Exception {
        Path target = tempDir.resolve("guiConfig.yml");
        ItemStack incomplete = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) incomplete.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(UUID.randomUUID(), null));
        incomplete.setItemMeta(meta);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("icons.list.player", incomplete);
        yaml.save(target.toFile());
        String original = Files.readString(target);

        assertThrows(IOException.class, () -> ConfigUpdater.update(
                getPlugin(), "guiConfig.yml", target.toFile(), List.of()));
        assertEquals(original, Files.readString(target));
    }

    @Test
    void configUpdaterDoesNotOverwriteMalformedExistingYaml() throws Exception {
        Path target = tempDir.resolve("guiConfig.yml");
        String original = "item: [unterminated\n";
        Files.writeString(target, original);

        assertThrows(IOException.class, () -> ConfigUpdater.update(
                getPlugin(), "guiConfig.yml", target.toFile(), List.of()));
        assertEquals(original, Files.readString(target));
    }
}
