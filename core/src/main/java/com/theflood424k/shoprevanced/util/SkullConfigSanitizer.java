package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Loads YAML configuration files that may contain player-head items without triggering
 * uncached Mojang session-server lookups.
 * <p>
 * Deserializing a {@code PLAYER_HEAD} item whose stored profile lacks texture data makes the
 * server queue a Mojang profile lookup the moment the item is constructed. Files are therefore
 * pre-scanned before Bukkit deserializes them:
 * <ul>
 *     <li>Files without skull markers are loaded normally.</li>
 *     <li>Complete skull profiles (with a textures property) are kept and their UUID field is
 *     normalized to the {@code uniqueId} string form; their texture is seeded into
 *     {@link PlayerHeadCache} so rendering never queues a lookup.</li>
 *     <li>Incomplete skull profiles are stripped before deserialization. Their owner UUID is
 *     returned so callers can re-attach a resolved profile lazily via {@link PlayerHeadCache}.</li>
 * </ul>
 * Sanitized files are never written back to disk. Shop saves preserve unresolved owners in
 * separate metadata until a complete profile is available.
 */
public final class SkullConfigSanitizer {

    private static final String[] SKULL_MARKERS = {
            "skull-owner", "SKULL", "PlayerProfile", "Properties", "player-profile"
    };

    /**
     * Result of a sanitized load.
     *
     * @param config             usable configuration
     * @param strippedHeadOwners configuration paths whose incomplete skull profiles were removed,
     *                           mapped to the profile owner UUID
     * @param loadSucceeded      false when the source could not be read or safely sanitized
     */
    public record SanitizedYaml(YamlConfiguration config, Map<String, UUID> strippedHeadOwners,
                                boolean loadSucceeded) {
        public SanitizedYaml {
            config = config == null ? new YamlConfiguration() : config;
            strippedHeadOwners = strippedHeadOwners == null ? Map.of() : Map.copyOf(strippedHeadOwners);
        }

        public SanitizedYaml(YamlConfiguration config, Map<String, UUID> strippedHeadOwners) {
            this(config, strippedHeadOwners, true);
        }

        public SanitizedYaml(YamlConfiguration config) {
            this(config, Map.of(), true);
        }

        private static SanitizedYaml failed() {
            return new SanitizedYaml(new YamlConfiguration(), Map.of(), false);
        }
    }

    private SkullConfigSanitizer() {
    }

    /**
     * Loads a configuration file safely, stripping incomplete skull profiles before deserialization.
     *
     * @param file the file to load
     * @return the sanitized configuration and the paths of stripped skull profiles
     */
    public static SanitizedYaml load(File file) {
        String raw;
        try {
            raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            warn("Unable to read " + file.getName() + " for skull profile sanitizing: " + e.getMessage());
            return SanitizedYaml.failed();
        }
        return parse(raw);
    }

    /**
     * Sanitizes raw YAML text, stripping incomplete skull profiles before deserialization.
     *
     * @param raw the raw file text
     * @return the sanitized configuration and the paths of stripped skull profiles
     */
    public static SanitizedYaml parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new SanitizedYaml(new YamlConfiguration());
        }

        if (!containsSkullMarker(raw)) {
            try {
                return new SanitizedYaml(loadFromBukkit(raw));
            } catch (InvalidConfigurationException e) {
                warn("Unable to parse YAML configuration: " + e.getMessage());
                return SanitizedYaml.failed();
            }
        }

        Object root;
        try {
            root = new Yaml(new SafeConstructor(new LoaderOptions())).load(raw);
        } catch (Exception e) {
            warn("Unable to pre-scan skull profiles; skipping the unsafe load: " + e.getMessage());
            return SanitizedYaml.failed();
        }
        if (!(root instanceof Map)) {
            if (root == null) return new SanitizedYaml(new YamlConfiguration());
            return SanitizedYaml.failed();
        }

        try {
            Map<String, UUID> stripped = sanitizeProfiles((Map<Object, Object>) root);
            DumperOptions dumperOptions = new DumperOptions();
            dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            dumperOptions.setIndent(2);
            String sanitized = new Yaml(dumperOptions).dump(root);
            return new SanitizedYaml(loadFromBukkit(sanitized), stripped);
        } catch (Exception e) {
            warn("Unable to sanitize skull profiles; skipping the unsafe load: " + e.getMessage());
            return SanitizedYaml.failed();
        }
    }

    /**
     * Safely loads a YAML stream that may contain serialized player-head items.
     *
     * @param reader source reader; the caller remains responsible for closing it
     * @return the sanitized configuration and stripped-owner metadata
     * @throws IOException when the stream cannot be read
     * @throws InvalidConfigurationException reserved for source compatibility; parse failures are
     *         reported by {@link SanitizedYaml#loadSucceeded()}
     */
    public static SanitizedYaml loadFromBukkit(Reader reader) throws IOException, InvalidConfigurationException {
        StringWriter writer = new StringWriter();
        reader.transferTo(writer);
        return parse(writer.toString());
    }

    private static YamlConfiguration loadFromBukkit(String yamlText) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.loadFromString(yamlText);
        } catch (InvalidConfigurationException e) {
            warn("Unable to parse YAML configuration: " + e.getMessage());
            throw e;
        }
        return config;
    }

    private static void warn(String message) {
        ShopRevanced plugin = ShopRevanced.getPlugin();
        if (plugin != null) {
            plugin.getLogger().warning(message);
        } else {
            java.util.logging.Logger.getLogger(SkullConfigSanitizer.class.getName()).warning(message);
        }
    }

    private static boolean containsSkullMarker(String raw) {
        for (String marker : SKULL_MARKERS) {
            if (raw.contains(marker)) return true;
        }
        return false;
    }

    static Map<String, UUID> sanitizeProfiles(Map<Object, Object> root) {
        Map<String, UUID> stripped = new LinkedHashMap<>();
        walk(root, "", stripped);
        return stripped;
    }

    @SuppressWarnings("unchecked")
    private static void walk(Map<Object, Object> node, String path, Map<String, UUID> stripped) {
        Object metaValue = node.get("meta");
        if (metaValue instanceof Map) {
            Map<Object, Object> meta = (Map<Object, Object>) metaValue;
            processSkullMeta(meta, path, stripped);
            if (containsOnlySerializationMarkers(meta, "==", "meta-type")) {
                node.remove("meta");
            }
        }
        Object componentsValue = node.get("components");
        if (componentsValue instanceof Map) {
            Map<Object, Object> components = (Map<Object, Object>) componentsValue;
            processSkullProfile(components, "player-profile", path, stripped);
            processSkullProfile(components, "minecraft:player-profile", path, stripped);
            if (containsOnlySerializationMarkers(components, "meta-type")) {
                node.remove("components");
            }
        }
        for (Map.Entry<Object, Object> entry : node.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String childPath = path.isEmpty() ? key : path + "." + key;
            if (entry.getValue() instanceof Map) {
                walk((Map<Object, Object>) entry.getValue(), childPath, stripped);
            } else if (entry.getValue() instanceof List) {
                walkList((List<Object>) entry.getValue(), childPath, stripped);
            }
        }
    }

    private static void walkList(List<Object> list, String path, Map<String, UUID> stripped) {
        for (int index = 0; index < list.size(); index++) {
            Object value = list.get(index);
            String childPath = path + "[" + index + "]";
            if (value instanceof Map) {
                walk((Map<Object, Object>) value, childPath, stripped);
            } else if (value instanceof List) {
                walkList((List<Object>) value, childPath, stripped);
            }
        }
    }

    private static boolean containsOnlySerializationMarkers(Map<Object, Object> container, String... markers) {
        List<String> markerList = List.of(markers);
        return container.keySet().stream().allMatch(key -> markerList.contains(String.valueOf(key)));
    }

    private static void processSkullMeta(Map<Object, Object> meta, String itemPath, Map<String, UUID> stripped) {
        Object metaType = meta.get("meta-type");
        if (!(metaType instanceof String type) || !type.equalsIgnoreCase("SKULL")) return;
        processSkullProfile(meta, "skull-owner", itemPath, stripped);
    }

    private static void processSkullProfile(Map<Object, Object> container, String profileKey,
                                            String itemPath, Map<String, UUID> stripped) {
        Object ownerValue = container.get(profileKey);
        if (ownerValue == null) return;

        UUID uuid = null;
        String texture = null;
        if (ownerValue instanceof Map<?, ?> ownerNode) {
            uuid = extractProfileUuid(ownerNode);
            texture = extractTextureValue(ownerNode);
        } else if (ownerValue instanceof String text) {
            uuid = parseProfileUuid(text);
        }

        if (texture != null && !texture.isBlank()) {
            Map<Object, Object> ownerNode = (Map<Object, Object>) (Map<?, ?>) ownerValue;
            // A fixed UUID plus textures is sufficient for Paper to apply the profile locally.
            // Texture-only custom heads receive a stable synthetic identity instead of a lookup.
            UUID completeProfileId = uuid != null ? uuid : PlayerHeadCache.textureProfileId(texture);
            ownerNode.put("uniqueId", completeProfileId.toString());
            ownerNode.remove("Id");
            ownerNode.remove("id");
            PlayerHeadCache.seedFromFile(completeProfileId, extractName(ownerNode), texture);
            return;
        }

        // A non-empty identity without a usable UUID cannot be restored by the lazy cache.
        // Fail the whole load so a later save cannot replace the source head with a generic one.
        if (uuid == null && hasUnrecoverableIdentity(ownerValue)) {
            throw new IllegalArgumentException("Player-head profile at " + itemPath
                    + " has no usable UUID or texture; refusing a destructive load");
        }

        // Empty serialization markers and blank owners are generic heads, not lookup requests.
        container.remove(profileKey);
        if (uuid != null) {
            stripped.put(itemPath, uuid);
        }
    }

    private static boolean hasUnrecoverableIdentity(Object ownerValue) {
        if (ownerValue instanceof String text) {
            return !text.isBlank();
        }
        if (ownerValue instanceof Map<?, ?> ownerNode) {
            for (Map.Entry<?, ?> entry : ownerNode.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if ("==".equals(key)) continue;
                Object value = entry.getValue();
                if (value == null) continue;
                if (value instanceof String text && text.isBlank()) continue;
                if (value instanceof Map<?, ?> map && map.isEmpty()) continue;
                if (value instanceof List<?> list && list.isEmpty()) continue;
                return true;
            }
            return false;
        }
        return ownerValue != null;
    }

    private static UUID extractProfileUuid(Map<?, ?> ownerNode) {
        Object uniqueId = ownerNode.get("uniqueId");
        if (uniqueId instanceof String text) {
            return parseProfileUuid(text);
        }
        for (String key : new String[]{"Id", "id"}) {
            Object rawId = ownerNode.get(key);
            if (rawId instanceof String text) {
                UUID parsed = parseProfileUuid(text);
                if (parsed != null) return parsed;
            }
            UUID fromArray = uuidFromNbtIntArray(rawId);
            if (fromArray != null) return fromArray;
        }
        return null;
    }

    private static UUID parseProfileUuid(String text) {
        UUID parsed = parseUuid(text);
        if (parsed != null) return parsed;
        parsed = parseUndashedUuid(text);
        return parsed != null ? parsed : uuidFromNbtIntArray(text);
    }

    private static UUID parseUuid(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static UUID parseUndashedUuid(String text) {
        if (text == null || text.length() != 32) return null;
        try {
            return UUID.fromString(text.replaceFirst(
                    "([0-9a-fA-F]{8})([0-9a-fA-F]{4})([0-9a-fA-F]{4})([0-9a-fA-F]{4})([0-9a-fA-F]{12})",
                    "$1-$2-$3-$4-$5"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Decodes an NBT-style int array UUID, e.g. {@code [I;-940982597,-1981660917,-1797831442,692841550]}.
     * When parsed from text the leading {@code I;} marker arrives as a string prefix on the first element.
     */
    private static UUID uuidFromNbtIntArray(Object raw) {
        if (raw instanceof String text) {
            String value = text.trim();
            if (!value.startsWith("[I;") || !value.endsWith("]")) return null;
            return uuidFromNbtIntArray(List.of(value.substring(3, value.length() - 1).split(",", -1)));
        }
        if (!(raw instanceof List<?> list) || list.size() != 4) return null;

        long[] parts = new long[4];
        for (int i = 0; i < 4; i++) {
            Object element = list.get(i);
            if (element instanceof Number number) {
                parts[i] = number.longValue();
            } else if (element instanceof String text) {
                String value = i == 0 && text.startsWith("I;") ? text.substring(2) : text;
                try {
                    parts[i] = Long.parseLong(value.trim());
                } catch (NumberFormatException e) {
                    return null;
                }
            } else {
                return null;
            }
        }
        return new UUID((parts[0] << 32) | (parts[1] & 0xFFFFFFFFL), (parts[2] << 32) | (parts[3] & 0xFFFFFFFFL));
    }

    private static String extractTextureValue(Map<?, ?> ownerNode) {
        for (String propertyKey : new String[]{"properties", "Properties"}) {
            Object raw = ownerNode.get(propertyKey);
            if (!(raw instanceof List<?> list)) continue;
            for (Object element : list) {
                if (element instanceof Map<?, ?> property && "textures".equals(String.valueOf(property.get("name")))) {
                    Object value = property.get("value");
                    if (value instanceof String text && !text.isBlank()) return text;
                }
            }
        }
        return null;
    }

    private static String extractName(Map<Object, Object> ownerNode) {
        Object name = ownerNode.get("name");
        return name instanceof String text ? text : null;
    }
}
