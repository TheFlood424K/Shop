package com.theflood424k.shoprevanced.util;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.theflood424k.shoprevanced.ShopRevanced;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Caches complete player-head profiles (name + base64 textures) by owner UUID and resolves
 * missing ones asynchronously, one unique lookup per player.
 * <p>
 * Paper queues an uncached Mojang session-server lookup for every {@code SkullMeta} that is
 * applied without texture data, and DivineMC 26.3 does not absorb those lookups with a
 * server-side profile-result cache. This cache is therefore the single point where owner
 * profiles are ever attached to heads:
 * <ul>
 *     <li>Only complete profiles (with a textures property) are ever attached.</li>
 *     <li>Floodgate/Bedrock UUIDs (most significant bits all zero) never trigger lookups.</li>
 *     <li>Lookups are deduplicated per UUID and cached in memory and on disk
 *     ({@code Data/playerHeadsCache.yml}), with a negative cache and retry backoff for failures.</li>
 * </ul>
 */
public final class PlayerHeadCache {

    /**
     * Complete, renderable head profile data.
     *
     * @param name         player name (nullable)
     * @param textureValue base64 textures property value
     */
    public record CachedHead(String name, String textureValue) {
        public CachedHead {
            if (textureValue == null || textureValue.isBlank()) {
                throw new IllegalArgumentException("textureValue must not be blank");
            }
        }
    }

    private static final String SESSION_SERVER_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(5);
    /** How long a failed lookup suppresses retries, so an unreachable or rate-limiting session server is never hammered. */
    private static final long FAILURE_RETRY_MILLIS = Duration.ofMinutes(10).toMillis();

    private static final Map<UUID, CachedHead> cache = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> lastFailedAt = new ConcurrentHashMap<>();
    private static final Map<UUID, CompletableFuture<Optional<CachedHead>>> pending = new ConcurrentHashMap<>();
    private static final AtomicBoolean saveScheduled = new AtomicBoolean(false);
    private static final AtomicBoolean saveDirty = new AtomicBoolean(false);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
    private static final Function<UUID, Optional<CachedHead>> DEFAULT_FETCHER = PlayerHeadCache::fetchProfileFromSessionServer;

    /** Profile fetch strategy; replaceable in tests so no test ever touches the network. */
    static volatile Function<UUID, Optional<CachedHead>> profileFetcher = DEFAULT_FETCHER;

    private PlayerHeadCache() {
    }

    /**
     * Checks whether a UUID belongs to a Floodgate/Bedrock player. Bedrock identities have no
     * Mojang session profile, so they must never be resolved through the session server.
     *
     * @param uuid the UUID to check
     * @return true when the UUID is null or a Bedrock UUID
     */
    public static boolean isBedrockUuid(UUID uuid) {
        return uuid == null || uuid.getMostSignificantBits() == 0L;
    }

    /**
     * Gets the cached complete profile for an owner.
     *
     * @param uuid owner UUID
     * @return the cached profile, or empty when unknown
     */
    public static Optional<CachedHead> getCached(UUID uuid) {
        if (uuid == null) return Optional.empty();
        return Optional.ofNullable(cache.get(uuid));
    }

    /**
     * Checks whether a complete, attachable profile is available for the owner.
     *
     * @param uuid owner UUID
     * @return true when a complete profile is cached
     */
    public static boolean hasCompleteProfile(UUID uuid) {
        return uuid != null && cache.containsKey(uuid);
    }

    /**
     * Requests an asynchronous lookup for the owner unless it is cached, recently failed, already
     * in flight, or a Bedrock identity. Failures back off before retrying.
     *
     * @param uuid owner UUID to resolve
     */
    public static void requestResolution(UUID uuid) {
        requestResolution(uuid, null);
    }

    /**
     * Requests an asynchronous lookup for the owner and invokes the callback once when a profile
     * becomes available. Every caller sharing an in-flight request can attach a callback without
     * triggering another lookup.
     *
     * @param uuid        owner UUID to resolve
     * @param onResolved  callback invoked immediately for a cache hit or on an async thread after
     *                    a successful resolution, nullable
     */
    public static void requestResolution(UUID uuid, Runnable onResolved) {
        if (isBedrockUuid(uuid)) return;

        CachedHead cached = cache.get(uuid);
        if (cached != null) {
            runCallback(onResolved, uuid);
            return;
        }
        if (!shouldAttemptLookup(uuid)) return;

        CompletableFuture<Optional<CachedHead>> newRequest = new CompletableFuture<>();
        CompletableFuture<Optional<CachedHead>> request = pending.putIfAbsent(uuid, newRequest);
        boolean startedHere = request == null;
        CompletableFuture<Optional<CachedHead>> sharedRequest = startedHere ? newRequest : request;

        if (onResolved != null) {
            sharedRequest.thenAccept(result -> {
                if (result.isPresent()) runCallback(onResolved, uuid);
            });
        }
        if (!startedHere) return;

        try {
            ShopRevanced.getPlugin().getFoliaLib().getScheduler().runAsync(task -> {
                Optional<CachedHead> result;
                try {
                    result = resolveNow(uuid);
                } catch (RuntimeException e) {
                    lastFailedAt.put(uuid, System.currentTimeMillis());
                    result = Optional.empty();
                    ShopRevanced.getPlugin().getLogger().warning("[Shop] Player-head resolution failed for "
                            + uuid + ": " + e.getMessage());
                }
                pending.remove(uuid, sharedRequest);
                sharedRequest.complete(result);
            });
        } catch (RuntimeException e) {
            lastFailedAt.put(uuid, System.currentTimeMillis());
            pending.remove(uuid, sharedRequest);
            sharedRequest.complete(Optional.empty());
        }
    }

    private static void runCallback(Runnable callback, UUID uuid) {
        if (callback == null) return;
        try {
            callback.run();
        } catch (RuntimeException e) {
            ShopRevanced plugin = ShopRevanced.getPlugin();
            if (plugin != null) {
                plugin.getLogger().warning("[Shop] Player-head callback failed for " + uuid + ": " + e.getMessage());
            }
        }
    }

    /**
     * Resolves an owner synchronously: returns the cached profile, or performs one fetch attempt
     * (honoring the Bedrock guard and failure backoff) and caches the result.
     *
     * @param uuid owner UUID
     * @return the resolved profile, or empty when unavailable
     */
    static Optional<CachedHead> resolveNow(UUID uuid) {
        if (isBedrockUuid(uuid)) return Optional.empty();

        CachedHead cached = cache.get(uuid);
        if (cached != null) return Optional.of(cached);
        if (!shouldAttemptLookup(uuid)) return Optional.empty();

        Long failedAt = lastFailedAt.get(uuid);
        if (failedAt != null && System.currentTimeMillis() - failedAt < FAILURE_RETRY_MILLIS) {
            return Optional.empty();
        }

        Optional<CachedHead> resolved;
        try {
            resolved = profileFetcher.apply(uuid);
        } catch (Exception e) {
            resolved = Optional.empty();
        }

        CachedHead concurrentlyCached = cache.get(uuid);
        if (concurrentlyCached != null) {
            lastFailedAt.remove(uuid);
            return Optional.of(concurrentlyCached);
        }
        if (resolved.isPresent()) {
            cache.put(uuid, resolved.get());
            lastFailedAt.remove(uuid);
            saveToDiskAsync();
        } else {
            lastFailedAt.put(uuid, System.currentTimeMillis());
        }
        return resolved;
    }

    private static boolean shouldAttemptLookup(UUID uuid) {
        if (isBedrockUuid(uuid)) return false;
        if (cache.containsKey(uuid)) return false;
        Long failedAt = lastFailedAt.get(uuid);
        return failedAt == null || System.currentTimeMillis() - failedAt >= FAILURE_RETRY_MILLIS;
    }

    /**
     * Attaches the cached complete profile to a player head, if one is available.
     * <p>
     * This is the only place owner profiles are attached to heads: profiles without textures are
     * never written to item meta, because applying them queues uncached session-server lookups.
     *
     * @param head  the head item to decorate
     * @param owner owner UUID
     * @return true when a complete profile was attached
     */
    public static boolean attachCompleteProfile(ItemStack head, UUID owner) {
        if (head == null || isBedrockUuid(owner)) return false;
        if (head.getType() != Material.PLAYER_HEAD) return false;

        ItemMeta meta = head.getItemMeta();
        if (!(meta instanceof SkullMeta skullMeta)) return false;

        PlayerProfile existing = skullMeta.getPlayerProfile();
        if (existing != null && existing.hasTextures() && owner.equals(existing.getId())) return true;

        CachedHead cached = cache.get(owner);
        if (cached == null) return false;
        PlayerProfile profile = Bukkit.createProfile(owner, cached.name());
        profile.setProperty(new ProfileProperty("textures", cached.textureValue()));
        skullMeta.setPlayerProfile(profile);
        head.setItemMeta(skullMeta);
        return true;
    }

    /**
     * Normalizes a player head supplied at runtime without resolving its profile. Incomplete
     * profiles are detached and their owner returned for lazy restoration. Texture-only profiles
     * receive a stable identity so applying their meta remains a local operation.
     *
     * @param head head item to normalize in place
     * @return the detached incomplete-profile owner, or {@code null} when no restoration is needed
     * @throws IllegalArgumentException when an incomplete profile has no UUID to restore
     */
    public static UUID normalizeRuntimeHead(ItemStack head) {
        if (head == null || head.getType() != Material.PLAYER_HEAD) return null;
        ItemMeta meta = head.getItemMeta();
        if (!(meta instanceof SkullMeta skullMeta)) return null;

        PlayerProfile profile = skullMeta.getPlayerProfile();
        if (profile == null) return null;
        String texture = profile.getProperties().stream()
                .filter(property -> "textures".equals(property.getName()))
                .map(ProfileProperty::getValue)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(null);
        if (texture != null) {
            UUID profileId = profile.getId();
            if (profileId == null) {
                profileId = textureProfileId(texture);
                PlayerProfile complete = Bukkit.createProfile(profileId, profile.getName());
                profile.getProperties().forEach(complete::setProperty);
                skullMeta.setPlayerProfile(complete);
                head.setItemMeta(skullMeta);
            }
            seedFromFile(profileId, profile.getName(), texture);
            return null;
        }

        UUID owner = profile.getId();
        if (owner == null) {
            throw new IllegalArgumentException("A player head with an incomplete profile must have an owner UUID");
        }
        skullMeta.setPlayerProfile(null);
        head.setItemMeta(skullMeta);
        return owner;
    }

    static UUID textureProfileId(String texture) {
        return UUID.nameUUIDFromBytes(("shop-texture:" + texture).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Seeds the cache from a joining player's own session profile, so their heads never need a
     * session-server lookup. Best effort: any failure is logged and ignored.
     *
     * @param player the joining player
     */
    public static void primeFromPlayer(Player player) {
        if (player == null || isBedrockUuid(player.getUniqueId())) return;
        try {
            PlayerProfile profile = player.getPlayerProfile();
            if (profile == null || !profile.hasTextures()) return;

            String texture = profile.getProperties().stream()
                    .filter(property -> "textures".equals(property.getName()))
                    .map(ProfileProperty::getValue)
                    .filter(value -> value != null && !value.isBlank())
                    .findFirst()
                    .orElse(null);
            if (texture == null) return;

            UUID uuid = player.getUniqueId();
            cache.put(uuid, new CachedHead(profile.getName(), texture));
            lastFailedAt.remove(uuid);
            saveToDiskAsync();
        } catch (RuntimeException e) {
            ShopRevanced.getPlugin().getLogger().debug("Unable to prime head cache for " + player.getName() + ": " + e.getMessage());
        }
    }

    /**
     * Seeds the cache from a complete profile found in a configuration file, without persisting
     * (the value already lives on disk in that file).
     *
     * @param uuid   owner UUID
     * @param name   player name, nullable
     * @param texture base64 textures property value
     */
    public static void seedFromFile(UUID uuid, String name, String texture) {
        if (isBedrockUuid(uuid) || texture == null || texture.isBlank()) return;
        cache.putIfAbsent(uuid, new CachedHead(name, texture));
        lastFailedAt.remove(uuid);
    }

    /**
     * Loads the persisted cache from {@code Data/playerHeadsCache.yml}.
     */
    public static void initialize() {
        File file = getCacheFile();
        if (!file.exists()) return;

        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : config.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            String texture = config.getString(key + ".texture");
            if (texture == null || texture.isBlank()) continue;
            cache.put(uuid, new CachedHead(config.getString(key + ".name"), texture));
        }
    }

    private static File getCacheFile() {
        return new File(new File(ShopRevanced.getPlugin().getDataFolder(), "Data"), "playerHeadsCache.yml");
    }

    private static void saveToDiskAsync() {
        ShopRevanced plugin = ShopRevanced.getPlugin();
        if (plugin == null) return;

        saveDirty.set(true);
        if (!saveScheduled.compareAndSet(false, true)) return;
        try {
            plugin.getFoliaLib().getScheduler().runAsync(task -> {
                try {
                    saveDirty.set(false);
                    saveToDisk();
                } finally {
                    saveScheduled.set(false);
                    if (saveDirty.get()) saveToDiskAsync();
                }
            });
        } catch (RuntimeException e) {
            saveScheduled.set(false);
        }
    }

    private static void saveToDisk() {
        try {
            YamlConfiguration config = new YamlConfiguration();
            for (Map.Entry<UUID, CachedHead> entry : cache.entrySet()) {
                config.set(entry.getKey().toString() + ".name", entry.getValue().name());
                config.set(entry.getKey().toString() + ".texture", entry.getValue().textureValue());
            }
            File file = getCacheFile();
            if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) return;
            config.save(file);
        } catch (IOException e) {
            ShopRevanced.getPlugin().getLogger().warning("Unable to save player head cache: " + e.getMessage());
        }
    }

    /**
     * Fetches name + textures for one UUID from the Mojang session server.
     */
    private static Optional<CachedHead> fetchProfileFromSessionServer(UUID uuid) {
        if (isBedrockUuid(uuid)) return Optional.empty();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(SESSION_SERVER_URL + uuid.toString().replace("-", "")))
                    .timeout(HTTP_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Optional.empty();

            JsonObject object = JsonParser.parseString(response.body()).getAsJsonObject();
            String name = object.has("name") && !object.get("name").isJsonNull() ? object.get("name").getAsString() : null;

            String texture = null;
            if (object.has("properties")) {
                for (JsonElement element : object.getAsJsonArray("properties")) {
                    JsonObject property = element.getAsJsonObject();
                    if ("textures".equals(property.get("name").getAsString())) {
                        texture = property.get("value").getAsString();
                        break;
                    }
                }
            }
            if (texture == null || texture.isBlank()) return Optional.empty();
            return Optional.of(new CachedHead(name, texture));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * Clears all cache state and restores the default fetcher. Test support only.
     */
    public static void resetForTesting() {
        cache.clear();
        lastFailedAt.clear();
        pending.clear();
        saveScheduled.set(false);
        saveDirty.set(false);
        profileFetcher = DEFAULT_FETCHER;
    }

    /**
     * Replaces the profile fetcher. Test support only; production uses the Mojang fetcher.
     *
     * @param fetcher fetcher to use for subsequent cache misses
     */
    public static void setProfileFetcherForTesting(Function<UUID, Optional<CachedHead>> fetcher) {
        profileFetcher = Objects.requireNonNull(fetcher, "fetcher");
    }
}
