package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SkullConfigSanitizerTest extends BaseMockBukkitTest {

    private static final UUID OWNER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String TEXTURE = "complete-base64-texture";

    @Test
    void stripsUuidOnlyProfileAndRecordsOwner() {
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse(headYaml("uniqueId: " + OWNER + "\n      name: Alex"));

        assertTrue(result.loadSucceeded());
        assertEquals(OWNER, result.strippedHeadOwners().get("item"));
        assertFalse(result.config().saveToString().contains("skull-owner:"));
        assertNull(result.config().get("item.meta.skull-owner"));
    }

    @Test
    void stripsScalarUuidAndRecordsOwner() {
        SkullConfigSanitizer.SanitizedYaml scalar = SkullConfigSanitizer.parse(headYaml(OWNER.toString())
                .replace("skull-owner:\n      ==: PlayerProfile\n      " + OWNER,
                        "skull-owner: " + OWNER));

        assertTrue(scalar.loadSucceeded());
        assertEquals(OWNER, scalar.strippedHeadOwners().get("item"));
    }

    @Test
    void malformedAndUnsupportedNonEmptyIdentitiesFailClosed() {
        SkullConfigSanitizer.SanitizedYaml invalidNbt = SkullConfigSanitizer.parse(headYaml("Id: '[I;1,2]'"));
        SkullConfigSanitizer.SanitizedYaml malformedUuid = SkullConfigSanitizer.parse(headYaml("uniqueId: not-a-uuid"));
        SkullConfigSanitizer.SanitizedYaml unsupportedScalar = SkullConfigSanitizer.parse(headYaml("ignored")
                .replace("skull-owner:\n      ==: PlayerProfile\n      ignored", "skull-owner: 42"));

        for (SkullConfigSanitizer.SanitizedYaml result : new SkullConfigSanitizer.SanitizedYaml[]{
                invalidNbt, malformedUuid, unsupportedScalar}) {
            assertFalse(result.loadSucceeded());
            assertTrue(result.strippedHeadOwners().isEmpty());
            assertTrue(result.config().getKeys(false).isEmpty());
        }
    }

    @Test
    void acceptsListAndStringNbtArrays() {
        String listForm = headYaml("Id:\n        - 305419896\n        - 305402420\n        - 305402420\n        - 1450744508");
        String stringForm = headYaml("Id: '[I;305419896,305402420,305402420,1450744508]'");

        assertEquals(OWNER, SkullConfigSanitizer.parse(listForm).strippedHeadOwners().get("item"));
        assertEquals(OWNER, SkullConfigSanitizer.parse(stringForm).strippedHeadOwners().get("item"));
    }

    @Test
    void reportedLegacyProfileIsStrippedBeforeItemDeserialization() {
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse(
                headYaml("Id: '[I;-940982597,-1981660917,-1797831442,692841550]'"));

        assertTrue(result.loadSucceeded());
        assertEquals(UUID.fromString("c7e9bebb-89e2-410b-94d7-44ee294bec4e"),
                result.strippedHeadOwners().get("item"));
        assertNotNull(result.config().getItemStack("item"));
        assertNull(((org.bukkit.inventory.meta.SkullMeta) result.config().getItemStack("item").getItemMeta())
                .getPlayerProfile());
    }

    @Test
    @SuppressWarnings("unchecked")
    void preservesCompleteProfileAndSeedsCache() {
        String profile = "uniqueId: " + OWNER + "\n"
                + "      properties:\n"
                + "        - name: textures\n"
                + "          value: " + TEXTURE;
        Map<Object, Object> root = rawYaml(headYaml(profile));
        Map<String, UUID> stripped = SkullConfigSanitizer.sanitizeProfiles(root);
        Map<?, ?> skullOwner = nestedMap(root, "item", "meta", "skull-owner");

        assertTrue(stripped.isEmpty());
        assertTrue(PlayerHeadCache.hasCompleteProfile(OWNER));
        assertEquals(TEXTURE, ((java.util.List<Map<String, String>>) skullOwner.get("properties"))
                .getFirst().get("value"));
    }

    @Test
    void textureOnlyProfileGetsDeterministicIdentity() {
        String profile = "properties:\n"
                + "        - name: textures\n"
                + "          value: " + TEXTURE;
        Map<Object, Object> first = rawYaml(headYaml(profile));
        SkullConfigSanitizer.sanitizeProfiles(first);
        PlayerHeadCache.resetForTesting();
        Map<Object, Object> second = rawYaml(headYaml(profile));
        SkullConfigSanitizer.sanitizeProfiles(second);

        UUID expected = UUID.nameUUIDFromBytes(("shop-texture:" + TEXTURE).getBytes(StandardCharsets.UTF_8));
        assertEquals(expected.toString(), nestedMap(first, "item", "meta", "skull-owner").get("uniqueId"));
        assertEquals(expected.toString(), nestedMap(second, "item", "meta", "skull-owner").get("uniqueId"));
        assertTrue(PlayerHeadCache.hasCompleteProfile(expected));
    }

    @Test
    void stripsIncompleteComponentProfileAndRecordsOwner() {
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse(
                componentHeadYaml("uniqueId: " + OWNER));

        assertTrue(result.loadSucceeded());
        assertEquals(OWNER, result.strippedHeadOwners().get("item"));
        assertNotNull(result.config().getItemStack("item"));
        assertNull(((org.bukkit.inventory.meta.SkullMeta) result.config().getItemStack("item").getItemMeta())
                .getPlayerProfile());
    }

    @Test
    void preservesCompleteComponentProfileAndSeedsCache() {
        String profile = "uniqueId: " + OWNER + "\n"
                + "      properties:\n"
                + "        - name: textures\n"
                + "          value: " + TEXTURE;
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse(componentHeadYaml(profile));

        assertTrue(result.loadSucceeded());
        assertTrue(result.strippedHeadOwners().isEmpty());
        assertNotNull(result.config().getItemStack("item"));
        assertTrue(PlayerHeadCache.hasCompleteProfile(OWNER));
        assertTrue(((org.bukkit.inventory.meta.SkullMeta) result.config().getItemStack("item").getItemMeta())
                .getPlayerProfile().hasTextures());
    }

    @Test
    void nestedListHeadUsesIndexedMetadataPath() {
        String yaml = "contents:\n"
                + "  - ==: org.bukkit.inventory.ItemStack\n"
                + "    v: 3955\n"
                + "    type: PLAYER_HEAD\n"
                + "    meta:\n"
                + "      ==: ItemMeta\n"
                + "      meta-type: SKULL\n"
                + "      skull-owner:\n"
                + "        ==: PlayerProfile\n"
                + "        uniqueId: " + OWNER + "\n";

        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse(yaml);

        assertTrue(result.loadSucceeded());
        assertEquals(OWNER, result.strippedHeadOwners().get("contents[0]"));
        assertFalse(result.config().saveToString().contains("skull-owner:"));
        assertNotNull(result.config().getList("contents"));
    }

    @Test
    void nameOnlyProfilesFailClosedInsteadOfBecomingGenericHeads() {
        SkullConfigSanitizer.SanitizedYaml mapped = SkullConfigSanitizer.parse(headYaml("name: Alex"));
        String scalarYaml = headYaml("ignored").replace(
                "skull-owner:\n      ==: PlayerProfile\n      ignored", "skull-owner: Alex");
        SkullConfigSanitizer.SanitizedYaml scalar = SkullConfigSanitizer.parse(scalarYaml);

        assertFalse(mapped.loadSucceeded());
        assertTrue(mapped.config().getKeys(false).isEmpty());
        assertFalse(scalar.loadSucceeded());
        assertTrue(scalar.config().getKeys(false).isEmpty());
    }

    @Test
    void malformedYamlFailsWithoutReturningUnsafeConfiguration() {
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.parse("item: [unterminated\n");

        assertFalse(result.loadSucceeded());
        assertTrue(result.config().getKeys(false).isEmpty());
        assertTrue(result.strippedHeadOwners().isEmpty());
    }

    @Test
    void readerApiUsesTheSameSanitizingPath() throws Exception {
        SkullConfigSanitizer.SanitizedYaml result = SkullConfigSanitizer.loadFromBukkit(
                new StringReader(headYaml("uniqueId: " + OWNER)));

        assertTrue(result.loadSucceeded());
        assertEquals(OWNER, result.strippedHeadOwners().get("item"));
        assertFalse(result.config().saveToString().contains("skull-owner:"));
    }

    private static String componentHeadYaml(String profile) {
        return "item:\n"
                + "  ==: org.bukkit.inventory.ItemStack\n"
                + "  schema_version: 1\n"
                + "  components:\n"
                + "    player-profile:\n"
                + "      " + profile + "\n"
                + "    meta-type: SKULL\n"
                + "  count: 1\n"
                + "  id: minecraft:player_head\n"
                + "  DataVersion: 1\n";
    }

    private static Map<Object, Object> rawYaml(String yaml) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new Yaml(new SafeConstructor(options)).load(yaml);
    }

    private static Map<?, ?> nestedMap(Map<?, ?> root, String... path) {
        Map<?, ?> current = root;
        for (String key : path) {
            current = (Map<?, ?>) current.get(key);
        }
        return current;
    }

    private static String headYaml(String ownerValue) {
        return "item:\n"
                + "  ==: org.bukkit.inventory.ItemStack\n"
                + "  v: 3955\n"
                + "  type: PLAYER_HEAD\n"
                + "  meta:\n"
                + "    ==: ItemMeta\n"
                + "    meta-type: SKULL\n"
                + "    skull-owner:\n"
                + "      ==: PlayerProfile\n"
                + "      " + ownerValue + "\n";
    }
}
