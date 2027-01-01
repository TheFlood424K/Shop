package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.AbstractDisplay;
import com.theflood424k.shoprevanced.display.Display;
import com.theflood424k.shoprevanced.display.DisplayDisabled;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.handler.ShopDisplayManager;
import com.theflood424k.shoprevanced.handler.ShopItemListManager;
import com.theflood424k.shoprevanced.handler.ShopSaveLoad;
import com.theflood424k.shoprevanced.handler.ShopStorage;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ComboShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.util.DisplayUtil;
import com.theflood424k.shoprevanced.util.ItemListType;
import com.theflood424k.shoprevanced.util.ShopRevancedLogger;
import com.theflood424k.shoprevanced.util.UtilMethods;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.AbstractMap.SimpleEntry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;


/**
 * Handles ShopRevanced management, storage, display, and lookup operations.
 * Manages all shops across the server, tracks player ownership, handles
 * chunk-based organization, and coordinates ShopRevanced display rendering.
 */
public class ShopRevancedHandler {

    public ShopRevanced plugin;

    private final ShopStorage storage;
    private final ShopSaveLoad saveLoad;
    private final ShopDisplayManager displayManager;
    private final ShopItemListManager itemListManager;

    private final ConcurrentHashMap<UUID, HashSet<Location>> playersWithActiveShopDisplays = new ConcurrentHashMap<>();
    private final Set<UUID> playersProcessingShopDisplays = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, Location> playersActiveShopDisplayTag = new ConcurrentHashMap<>();

    private UUID adminUUID;

    // Map to track player last processed locations for movement-based display updates
    private final ConcurrentHashMap<UUID, Location> lastProcessedLocations = new ConcurrentHashMap<>();

    /**
     * Creates a new ShopRevancedHandler and initializes shops and displays.
     *
     * @param instance The plugin instance
     */
    public ShopRevancedHandler(ShopRevanced instance) {
        plugin = instance;
        storage = new ShopStorage(plugin);
        saveLoad = new ShopSaveLoad(plugin, storage);
        displayManager = new ShopDisplayManager(plugin, storage);
        itemListManager = new ShopItemListManager(plugin);
        adminUUID = storage.getAdminUUID();
        itemListManager.initItemList();

        plugin.getFoliaLib().getScheduler().runLater(() -> {
            saveLoad.loadShops();
        }, 100);
    }

    /**
     * Creates a Paper-backed display instance at the specified location.
     *
     * <p>MockBukkit does not implement the region/entity schedulers the
     * Paper-backed display relies on, so displays are disabled there and the
     * plugin falls back to chat-based prompts.</p>
     *
     * @param loc The location to create the display at
     * @return A new display instance
     */
    public AbstractDisplay createDisplay(Location loc) {
        if (plugin.isMockBukkit()) {
            return new DisplayDisabled(loc);
        }
        return new Display(loc);
    }

    /**
     * Gets a ShopRevanced by its sign location.
     *
     * @param loc The sign location of the ShopRevanced
     * @return The ShopRevanced at the location, or null if none exists
     */
    public AbstractShop getShop(Location loc) {
        return storage.getShop(loc);
    }

    /**
     * Gets a ShopRevanced by its chest block.
     *
     * @param shopChest The chest block of the ShopRevanced
     * @return The ShopRevanced associated with the chest, or null if none exists
     */
    public AbstractShop getShopByChest(Block shopChest) {
        return storage.getShopByChest(shopChest);
    }

    /**
     * Gets a ShopRevanced touching the specified block.
     *
     * @param block The block to check for adjacent shops
     * @return The ShopRevanced touching the block, or null if none exists
     */
    public AbstractShop getShopTouchingBlock(Block block){
        return storage.getShopTouchingBlock(block);
    }

    /**
     * Adds a ShopRevanced to the handler's tracking structures.
     *
     * @param ShopRevanced The ShopRevanced to add
     */
    public void addShop(AbstractShop shop) {
        storage.addShop(shop);
    }

    /**
     * Removes a ShopRevanced from the handler's tracking structures.
     * This method should only be used by AbstractShop object to delete.
     *
     * @param ShopRevanced The ShopRevanced to remove
     * @param forceSave Whether to force immediate save
     */
    public void removeShop(AbstractShop shop, boolean forceSave) {
        storage.removeShop(shop, forceSave);
        if (forceSave) {
            this.saveShops(shop.getOwnerUUID(), true);
        }
    }

    /**
     * Processes all unloaded shops in the specified chunk.
     *
     * @param chunk The chunk containing unloaded shops
     */
    public void processUnloadedShopsInChunk(Chunk chunk){
        storage.processUnloadedShopsInChunk(chunk);
    }

    /**
     * Adds a ShopRevanced to the unloaded shops list for its chunk.
     *
     * @param ShopRevanced The ShopRevanced to add
     */
    public void addUnloadedShopToChunkList(AbstractShop shop){
        storage.addUnloadedShopToChunkList(shop);
    }

    /**
     * Gets all shops on the server.
     *
     * @return List of all shops
     */
    public List<AbstractShop> getAllShops(){
        return storage.getAllShops();
    }

    /**
     * Gets all shops owned by the specified player.
     *
     * @param player The player's UUID
     * @return List of shops owned by the player
     */
    public List<AbstractShop> getShops(UUID player){
        return storage.getShops(player);
    }

    /**
     * Gets the number of shops that need to be saved for the player.
     *
     * @param player The player's UUID
     * @return Number of shops needing save
     */
    public int numShopsNeedSave(UUID player){
        return storage.numShopsNeedSave(player);
    }

    /**
     * Gets all shops selling or buying the specified item.
     *
     * @param itemStack The item to search for
     * @return List of shops dealing with the item
     */
    public List<AbstractShop> getShopsByItem(ItemStack itemStack){
        return storage.getShopsByItem(itemStack);
    }

    // Note: this is resource intensive on large servers, maybe refactor at some point
    /**
     * Gets all offline players that own shops.
     *
     * @return List of ShopRevanced owners
     */
    public List<OfflinePlayer> getShopOwners(){
        return storage.getShopOwners();
    }

    /**
     * Gets all UUIDs of players that own shops.
     *
     * @return List of ShopRevanced owner UUIDs
     */
    public List<UUID> getShopOwnerUUIDs(){
        return storage.getShopOwnerUUIDs();
    }

    /**
     * Gets ShopRevanced locations for a player.
     *
     * @param player The player's UUID
     * @return List of ShopRevanced locations
     */
    private CopyOnWriteArrayList<Location> getShopLocations(UUID player){
        return storage.getShopLocations(player);
    }

    /**
     * Gets ShopRevanced locations for a chunk.
     *
     * @param chunkKey The chunk key
     * @return List of ShopRevanced locations
     */
    CopyOnWriteArrayList<Location> getShopLocations(String chunkKey){
        return storage.getShopLocations(chunkKey);
    }

    /**
     * Gets ShopRevanced locations near a specific location within a default radius of 1 chunk
     * (which covers a 3x3 chunk area)
     * 
     * @param location The center location to search around
     * @return HashSet of ShopRevanced locations in the surrounding chunks
     */
    public HashSet<Location> getShopLocationsNearLocation(Location location) {
        return getShopLocationsNearLocation(location, plugin.getShopSearchRadius());
    }

    /**
     * Gets ShopRevanced locations near a specific location within a specified chunk radius
     * 
     * @param location The center location to search around
     * @param chunkRadius The radius (in chunks) to search around the center location
     *                    A radius of 1 means a 3x3 chunk area, 2 means 5x5, etc.
     * @return HashSet of ShopRevanced locations in the surrounding chunks
     */
    public HashSet<Location> getShopLocationsNearLocation(Location location, int chunkRadius) {
        if (chunkRadius < 0) {
            throw new IllegalArgumentException("Chunk radius cannot be negative");
        }
        
        int chunkX = UtilMethods.getChunkX(location);
        int chunkZ = UtilMethods.getChunkZ(location);
        String worldName = location.getWorld().getName();
        
        HashSet<Location> shopsNearLocation = new HashSet<>();
        
        // Loop through all chunks in the specified radius
        for (int x = -chunkRadius; x <= chunkRadius; x++) {
            for (int z = -chunkRadius; z <= chunkRadius; z++) {
                String chunkKey = UtilMethods.createChunkKey(worldName, chunkX + x, chunkZ + z);
                List<Location> shopLocations = getShopLocations(chunkKey);
                shopsNearLocation.addAll(shopLocations);
            }
        }
        
        return shopsNearLocation;
    }

    /**
     * Gets actual ShopRevanced objects near a specific location within the default radius
     * 
     * @param location The center location to search around
     * @return List of shops in the surrounding chunks
     */
    public List<AbstractShop> getShopsNearLocation(Location location) {
        return getShopsNearLocation(location, plugin.getShopSearchRadius());
    }

    /**
     * Gets actual ShopRevanced objects near a specific location within a specified chunk radius
     * 
     * @param location The center location to search around
     * @param chunkRadius The radius (in chunks) to search around the center location
     * @return List of shops in the surrounding chunks
     */
    public List<AbstractShop> getShopsNearLocation(Location location, int chunkRadius) {
        List<AbstractShop> shopsNearLocation = new ArrayList<>();
        
        // Get ShopRevanced locations in the specified radius
        for (Location shopLocation : getShopLocationsNearLocation(location, chunkRadius)) {
            AbstractShop shop = getShop(shopLocation);
            if (shop != null) {
                shopsNearLocation.add(shop);
            }
        }
        
        return shopsNearLocation;
    }

    /**
     * Gets ShopRevanced locations near a specific location within a specified chunk radius,
     * filtered by maximum distance in blocks.
     * 
     * @param location The center location to search around
     * @param chunkRadius The radius (in chunks) to search around the center location
     * @param maxDistanceSquared The maximum squared distance (in blocks) to include shops
     *                          Using squared distance avoids expensive square root calculations
     * @return HashSet of ShopRevanced locations within the distance limit
     */
    public HashSet<Location> getShopLocationsNearLocationWithinDistance(Location location, int chunkRadius, double maxDistanceSquared) {
        HashSet<Location> nearbyLocations = getShopLocationsNearLocation(location, chunkRadius);
        HashSet<Location> filteredLocations = new HashSet<>();
        
        // Filter by distance
        for (Location shopLocation : nearbyLocations) {
            // Using distanceSquared is more efficient than distance
            try {
                if (location.distanceSquared(shopLocation) <= maxDistanceSquared) {
                    filteredLocations.add(shopLocation);
                }
            } catch (Exception e) {
                // distanceSquared does not exist in MockBukkit and this is the easiest way to disable it
            }
        }
        
        return filteredLocations;
    }

    /**
     * Gets actual ShopRevanced objects near a specific location within a specified radius in blocks
     * 
     * @param location The center location to search around
     * @param chunkRadius The radius (in chunks) to search around the center location
     * @param maxDistance The maximum distance (in blocks) to include shops
     * @return List of shops within the distance limit
     */
    public List<AbstractShop> getShopsNearLocationWithinDistance(Location location, int chunkRadius, double maxDistance) {
        List<AbstractShop> shops = new ArrayList<>();
        double maxDistanceSquared = maxDistance * maxDistance;
        
        for (Location shopLocation : getShopLocationsNearLocationWithinDistance(location, chunkRadius, maxDistanceSquared)) {
            AbstractShop shop = getShop(shopLocation);
            if (shop != null) {
                shops.add(shop);
            }
        }
        
        return shops;
    }

    /**
     * Runs a task scoped to the player's entity. On Folia servers this uses
     * FoliaLib's region/entity-owned scheduling so world/entity access stays on
     * the correct region thread. On non-Folia (Paper/DivineMC) servers,
     * FoliaLib's {@code runAtEntityLater} silently no-ops (there is no entity
     * region), so the task is run synchronously instead so displays actually
     * spawn and reveal.
     *
     * @param player   The player/entity to scope the task to
     * @param task     The task to run
     * @param delayTicks Delay in ticks; honored on Folia, ignored otherwise
     */
    private void runEntityTask(Player player, Runnable task, long delayTicks) {
        if (isFolia()) {
            plugin.getFoliaLib().getScheduler().runAtEntityLater(player, task, delayTicks);
        } else {
            task.run();
        }
    }

    /**
     * Detects whether the plugin is running on a Folia server using FoliaLib's
     * own implementation-type detection. Paper-family servers (including
     * DivineMC) report {@code PAPER}, not {@code FOLIA}, so their display
     * tasks are run synchronously instead of being deferred to FoliaLib's
     * {@code runAtEntityLater}, which would not execute on a non-Folia server.
     *
     * @return true if running on Folia, false on Paper/DivineMC/other
     */
    private boolean isFolia() {
        return plugin.getFoliaLib() != null && plugin.getFoliaLib().isFolia();
    }

    /**
     * Processes ShopRevanced displays near the specified player.
     *
     * @param player The player to update displays for
     */
    public void processShopDisplaysNearPlayer(Player player){
        // If the player is already being processed, don't start another process
        if (playersProcessingShopDisplays.contains(player.getUniqueId())) {
                    plugin.getLogger().debug("[ShopDisplayDebug] Skip player=" + player.getName() + " reason=already_processing_shop_displays");
            return;
        }
        
        // Get current player location
        Location currentLocation = player.getLocation();
        
        // Check if player has moved enough to warrant processing
        Location lastLocation = lastProcessedLocations.get(player.getUniqueId());
        double movementThreshold = plugin.getDisplayMovementThreshold();
        
        // Skip processing if player hasn't moved enough and this isn't the first check
        if (lastLocation != null && 
            lastLocation.getWorld().equals(currentLocation.getWorld()) && 
            lastLocation.distanceSquared(currentLocation) < (movementThreshold * movementThreshold)) {
                    plugin.getLogger().debug("[ShopDisplayDebug] Skip player=" + player.getName() + " reason=movement_threshold distanceSquared=" + lastLocation.distanceSquared(currentLocation) + " thresholdSquared=" + (movementThreshold * movementThreshold));
            return;
        }
        
        // Mark player as being processed to prevent concurrent processing
        playersProcessingShopDisplays.add(player.getUniqueId());
        
        // Process displays on the player's entity (Folia) or synchronously (non-Folia)
        runEntityTask(player, () -> {
            try {
                // Use a local variable for current location to avoid race conditions
                Location playerLocation = player.getLocation();
                
                // Update the last processed location immediately to prevent multiple processings
                lastProcessedLocations.put(player.getUniqueId(), playerLocation.clone());
                
                // Get all ShopRevanced locations within the maximum display distance in one batch
                HashSet<Location> nearbyShopLocations = getShopLocationsNearLocationWithinDistance(
                    playerLocation, 
                    plugin.getShopSearchRadius(), 
                    plugin.getMaxShopDisplayDistance() * plugin.getMaxShopDisplayDistance()
                );
                
                plugin.getLogger().debug("[ShopDisplayDebug] Heartbeat player=" + player.getName()
                    + " shopsConsidered=" + nearbyShopLocations.size()
                    + " maxShopDisplayDistance=" + plugin.getMaxShopDisplayDistance()
                    + " searchRadius=" + plugin.getShopSearchRadius()
                    + " interval=" + plugin.getDisplayProcessInterval()
                    + " movementThreshold=" + movementThreshold);
                
                // Create a batch operation for all displays to minimize interference
                // This helps prevent the "bouncing" effect when displays are created one by one
                processBatchDisplayUpdates(player, playerLocation, nearbyShopLocations);
                
            } catch (Exception e) {
                plugin.getLogger().warning("Error processing ShopRevanced displays for player " + player.getName());
                e.printStackTrace();
            } finally {
                // Always ensure player is removed from processing list
                playersProcessingShopDisplays.remove(player.getUniqueId());
            }
        }, 1);
    }

    /**
     * Process all ShopRevanced displays in a single coordinated batch to minimize visual artifacts
     * @param player The player to update displays for
     * @param playerLocation The player's current location
     * @param shopLocations Set of ShopRevanced locations to process
     */
    private void processBatchDisplayUpdates(Player player, Location playerLocation, HashSet<Location> shopLocations) {
        if (!player.isOnline()) return;

        java.util.concurrent.atomic.AtomicInteger nullShopSkips = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger distanceSkips = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger spawnAttempts = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger removalCount = new java.util.concurrent.atomic.AtomicInteger(0);

        plugin.getLogger().debug("[ShopDisplayDebug] Heartbeat player=" + player.getName()
            + " shopsConsidered=" + shopLocations.size()
            + " maxShopDisplayDistance=" + plugin.getMaxShopDisplayDistance()
            + " searchRadius=" + plugin.getShopSearchRadius()
            + " interval=" + plugin.getDisplayProcessInterval());
        
        // First, collect all displays that need to be shown and those that need to be removed
        HashSet<Location> displaysToShow = new HashSet<>();
        HashSet<Location> displaysToRemove = new HashSet<>();
        
        // Determine which displays to show and which to remove
        for (Location shopLocation : shopLocations) {
            AbstractShop shop = getShop(shopLocation);
            if (shop == null) {
                nullShopSkips.incrementAndGet();
                            plugin.getLogger().debug("[ShopDisplayDebug] Skip shopLocation=" + shopLocation + " reason=null_shop");
                continue;
            }

            double distance = playerLocation.distance(shop.getSignLocation());

            // Evaluate display gates for all shops within max display distance
            DisplayType displayType = null;
            boolean blocked = false;
            Location intendedSpecLocation = null;
            Material blockingMaterial = null;
            try {
                displayType = shop.getDisplay().getType();
                if (displayType == null) {
                    displayType = plugin.getDisplayType();
                }

                            // Compute the spec location where the display entity would actually spawn
                            intendedSpecLocation = AbstractDisplay.getSpecLocation(shop, displayType);

                            // Check if the blocking location is blocked (solid/non-intrusive block at the position
                            // that would visually obstruct the display). For ITEM displays this is the block above
                            // the chest; for other types it's the spec location itself.
                            Location blockingCheckLocation = AbstractDisplay.getBlockingCheckLocation(shop, displayType);
                            if (blockingCheckLocation != null && blockingCheckLocation.getWorld() != null) {
                                Block blockAtSpec = blockingCheckLocation.getBlock();
                                blockingMaterial = blockAtSpec.getType();
                                boolean isSolidAtSpec = !UtilMethods.materialIsNonIntrusive(blockingMaterial);
                                blocked = isSolidAtSpec && plugin.getConfigManager().forceDisplayToNoneIfBlocked();
                }
            } catch (Exception exception) {
                plugin.getLogger().warning("[ShopDisplayDebug] shop=" + shopLocation + " error evaluating gates: " + exception.getMessage());
            }

            // Per-shop detail for shops within 32 blocks of the player
            if (distance <= 32.0) {
                            Location blockingCheckLocation = AbstractDisplay.getBlockingCheckLocation(shop, displayType);
                            plugin.getLogger().debug("[ShopDisplayDebug] Shop signLocation=" + shopLocation
                    + " chestLocation=" + shop.getChestLocation()
                    + " displayType=" + displayType
                    + " cycle=" + java.util.Arrays.toString(plugin.getDisplayCycle())
                                + " blocked=" + blocked
                                + " intendedSpecLocation=" + intendedSpecLocation
                                + " blockingCheckLocation=" + blockingCheckLocation
                                + " blockingMaterial=" + blockingMaterial
                    + " distance=" + String.format("%.2f", distance)
                    + " forceDisplayToNoneIfBlocked=" + plugin.getConfigManager().forceDisplayToNoneIfBlocked());
            }

            // Skip display if blocked and forceDisplayToNoneIfBlocked is enabled, or if display type is NONE
            if (blocked) {
                plugin.getLogger().debug("[ShopDisplayDebug] Skip spawn shop=" + shopLocation
                    + " reason=blocked_position"
                    + " intendedSpecLocation=" + intendedSpecLocation
                    + " blockingMaterial=" + blockingMaterial
                    + " displayType=" + displayType
                    + " action=suppressed_forceDisplayToNoneIfBlocked");
            } else if (displayType == DisplayType.NONE) {
                plugin.getLogger().debug("[ShopDisplayDebug] Skip spawn shop=" + shopLocation
                    + " reason=display_type_none"
                    + " displayType=" + displayType);
            } else if (distance <= plugin.getMaxShopDisplayDistance()) {
                // Within display distance, should be shown (inclusive boundary)
                displaysToShow.add(shopLocation);
            } else {
                // Too far, should be removed
                distanceSkips.incrementAndGet();
                displaysToRemove.add(shopLocation);
            }
        }
        
        // Also identify any current displays that are no longer in range
        if (playersWithActiveShopDisplays.containsKey(player.getUniqueId())) {
            HashSet<Location> activeDisplays = new HashSet<>(playersWithActiveShopDisplays.get(player.getUniqueId()));
            for (Location displayLocation : activeDisplays) {
                if (!shopLocations.contains(displayLocation)) {
                    displaysToRemove.add(displayLocation);
                }
            }
        }
        
        // Process removals first to prevent interference with new spawns
        for (Location locationToRemove : displaysToRemove) {
            AbstractShop shop = getShop(locationToRemove);
            if (shop != null) {
                shop.getDisplay().remove(player);
                removeActiveShopDisplay(player, locationToRemove);
                removalCount.incrementAndGet();
                        plugin.getLogger().debug("[ShopDisplayDebug] Removal shop=" + locationToRemove + " result=removed");
            }
        }
        
        // Short delay before processing additions to ensure removals are complete
        // This helps prevent the visual "refresh" effect
        runEntityTask(player, () -> {
            // Now process additions in priority order (closest first)
            List<Map.Entry<Location, Double>> sortedLocations = new ArrayList<>();
            
            for (Location locationToShow : displaysToShow) {
                if (!hasActiveDisplay(player, locationToShow)) {
                    double distance = playerLocation.distance(locationToShow);
                    sortedLocations.add(new SimpleEntry<>(locationToShow, distance));
                }
            }
            
            // Sort by distance (closest first)
            sortedLocations.sort(Comparator.comparing(Map.Entry::getValue));
            
            // Process in distance order with small delays between batches to reduce visual clutter
            // Use configurable batch size from config
            int batchSize = plugin.getDisplayBatchSize();
            int batchDelay = plugin.getDisplayBatchDelay();
            int totalBatches = (sortedLocations.size() + batchSize - 1) / batchSize;
            
            plugin.getLogger().debug("Creating " + sortedLocations.size() + " displays in " + totalBatches + " batches for " + player.getName());
            
            for (int batch = 0; batch < totalBatches; batch++) {
                final int currentBatch = batch;
                
                // Add a configurable delay between batches
                runEntityTask(player, () -> {
                    if (!player.isOnline()) return;
                    
                    int startIndex = currentBatch * batchSize;
                    int endIndex = Math.min(startIndex + batchSize, sortedLocations.size());
                    
                    for (int i = startIndex; i < endIndex; i++) {
                        Location locationToShow = sortedLocations.get(i).getKey();
                        AbstractShop shop = getShop(locationToShow);
                        
                        if (shop == null) {
                                                    plugin.getLogger().debug("[ShopDisplayDebug] Skip spawn shop=" + locationToShow + " reason=null_shop");
                            continue;
                        }
                        if (!player.isOnline()) {
                                                    plugin.getLogger().debug("[ShopDisplayDebug] Skip spawn shop=" + locationToShow + " reason=player_offline");
                            break;
                        }
                        spawnAttempts.incrementAndGet();
                        try {
                            shop.getDisplay().spawn(player);
                            addActiveShopDisplay(player, locationToShow);
                                                    plugin.getLogger().debug("[ShopDisplayDebug] Spawn attempt shop=" + locationToShow + " result=spawn_scheduled");
                        } catch (Exception exception) {
                                                    plugin.getLogger().warning("[ShopDisplayDebug] Spawn attempt shop=" + locationToShow + " result=exception " + exception.getMessage());
                        }
                    }
                }, batch * batchDelay); // Configurable delay between batches
            }
            
            plugin.getLogger().debug("[ShopDisplayDebug] Batch summary player=" + player.getName()
                + " shopsConsidered=" + shopLocations.size()
                + " nullShopSkips=" + nullShopSkips.get()
                + " distanceSkips=" + distanceSkips.get()
                + " spawnAttempts=" + spawnAttempts.get()
                + " removals=" + removalCount.get());
        }, 2); // 2 tick delay after removals
    }

    /**
     * Clears all ShopRevanced displays near the specified player.
     *
     * @param player The player
     */
    public void clearShopDisplaysNearPlayer(Player player){
        if(playersWithActiveShopDisplays.containsKey(player.getUniqueId()))
            playersWithActiveShopDisplays.remove(player.getUniqueId());
        
        // Also remove player from last processed locations
        lastProcessedLocations.remove(player.getUniqueId());
        
        // Also remove from processing list to avoid any potential deadlocks
        playersProcessingShopDisplays.remove(player.getUniqueId());
    }

    /**
     * Force ShopRevanced display processing for a player, ignoring movement threshold checks.
     * This should be called after teleportation or world changes. This entry point must never
     * silently drop the request: join, teleport, chunk-load, and shop-creation flows all rely
     * on it spawning displays even for a player who has not moved.
     *
     * @param player The player to process ShopRevanced displays for
     */
    public void forceProcessShopDisplaysNearPlayer(Player player) {
        // Remove from processing list if somehow still in there
        playersProcessingShopDisplays.remove(player.getUniqueId());
        
        // Remove any previous location tracking
        lastProcessedLocations.remove(player.getUniqueId());
        
        plugin.getLogger().debug("[ShopDisplayDebug] forceProcess start player=" + player.getName() + " map_size=" + playersWithActiveShopDisplays.size());
        
        // Run synchronously on non-Folia (Paper/DivineMC) so the display spawns immediately and
        // is not silently deferred by FoliaLib's runAtEntityLater, which does not execute on
        // non-Folia servers. On Folia this stays entity-region scoped.
        runEntityTask(player, () -> {
            plugin.getLogger().debug("[ShopDisplayDebug] forceProcess lambda start player=" + player.getName() + " online=" + player.isOnline() + " map_size=" + playersWithActiveShopDisplays.size());
            if (!player.isOnline()) {
                plugin.getLogger().debug("[ShopDisplayDebug] forceProcess lambda skip player=" + player.getName() + " reason=offline");
                return;
            }
            // Clear all existing displays for this player to ensure a clean slate
            if (playersWithActiveShopDisplays.containsKey(player.getUniqueId())) {
                HashSet<Location> displays = playersWithActiveShopDisplays.get(player.getUniqueId());
                if (displays != null) {
                    plugin.getLogger().debug("[ShopDisplayDebug] forceProcess cleanup player=" + player.getName() + " display_count=" + displays.size());
                    for (Location displayLoc : new HashSet<>(displays)) {
                        AbstractShop shop = getShop(displayLoc);
                        if (shop != null) {
                            plugin.getLogger().debug("[ShopDisplayDebug] forceProcess cleanup calling remove player=" + player.getName() + " shop=" + displayLoc);
                            shop.getDisplay().remove(player);
                        } else {
                            plugin.getLogger().debug("[ShopDisplayDebug] forceProcess cleanup getShop returned null for " + displayLoc);
                        }
                    }
                }
                playersWithActiveShopDisplays.remove(player.getUniqueId());
                plugin.getLogger().debug("[ShopDisplayDebug] forceProcess cleanup removed player from map player=" + player.getName() + " map_size=" + playersWithActiveShopDisplays.size());
            } else {
                plugin.getLogger().debug("[ShopDisplayDebug] forceProcess cleanup player=" + player.getName() + " not in map");
            }
            
            processShopDisplaysNearPlayer(player);
        }, 1);
    }

    /**
     * Checks if a player has an active display at the specified ShopRevanced location.
     *
     * @param player The player to check
     * @param shopSignLocation The ShopRevanced sign location
     * @return true if the player has an active display
     */
    public boolean hasActiveDisplay(Player player, Location shopSignLocation) {
        HashSet<Location> shops = playersWithActiveShopDisplays.get(player.getUniqueId());
        return shops != null && shops.contains(shopSignLocation);
    }

    /**
     * Adds an active ShopRevanced display for a player.
     *
     * @param player The player
     * @param shopSignLocation The ShopRevanced sign location
     */
    public void addActiveShopDisplay(Player player, Location shopSignLocation){
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] Handler.addActiveShopDisplay player=" + player.getName() + " shop=" + shopSignLocation + " map_before=" + playersWithActiveShopDisplays.get(player.getUniqueId()));
        HashSet<Location> shops;
        if(playersWithActiveShopDisplays.containsKey(player.getUniqueId())){
            shops = playersWithActiveShopDisplays.get(player.getUniqueId());
        }
        else{
            shops = new HashSet<>();
        }
        shops.add(shopSignLocation);
        playersWithActiveShopDisplays.put(player.getUniqueId(), shops);
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] Handler.addActiveShopDisplay player=" + player.getName() + " map_after=" + playersWithActiveShopDisplays.get(player.getUniqueId()));
    }

    /**
     * Removes an active ShopRevanced display for a player.
     *
     * @param player The player
     * @param shopSignLocation The ShopRevanced sign location
     */
    public void removeActiveShopDisplay(Player player, Location shopSignLocation){
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] Handler.removeActiveShopDisplay player=" + player.getName() + " shop=" + shopSignLocation + " map_before=" + playersWithActiveShopDisplays.get(player.getUniqueId()));
        HashSet<Location> shops;
        if(playersWithActiveShopDisplays.containsKey(player.getUniqueId())){
            shops = playersWithActiveShopDisplays.get(player.getUniqueId());
            shops.remove(shopSignLocation);
        }
        else{
            shops = new HashSet<>();
        }
        playersWithActiveShopDisplays.put(player.getUniqueId(), shops);
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] Handler.removeActiveShopDisplay player=" + player.getName() + " map_after=" + playersWithActiveShopDisplays.get(player.getUniqueId()));
    }

    /**
     * Returns an immutable copy of the sign locations of the shop displays currently active for
     * the player, as tracked by this handler. The tracking is kept in sync by the display
     * pipeline's reveal and hide paths, so it reflects every display the player can currently see.
     *
     * @param player The player
     * @return The sign locations of the player's active shop displays; empty if none are active
     */
    public Set<Location> getActiveShopDisplayLocations(Player player) {
        HashSet<Location> displays = playersWithActiveShopDisplays.get(player.getUniqueId());
        return displays == null ? Set.of() : Set.copyOf(displays);
    }

    /**
     * Adds an active ShopRevanced display tag for a player.
     *
     * @param player The player
     * @param shopSignLocation The ShopRevanced sign location
     */
    public void addActiveShopDisplayTag(Player player, Location shopSignLocation) {
        if (playersActiveShopDisplayTag.containsKey(player.getUniqueId())) {
            Location oldShopSignLocation = playersActiveShopDisplayTag.get(player.getUniqueId());

            if (!oldShopSignLocation.equals(shopSignLocation)) {
                AbstractShop oldShop = getShop(oldShopSignLocation);
                if (oldShop != null && oldShop.getDisplay() != null) {
                    // Use a separate task to remove the old display to avoid interference
                    plugin.getFoliaLib().getScheduler().runAtEntityLater(player, () -> {
                        if (player.isOnline()) {
                            oldShop.getDisplay().removeDisplayEntities(player, true);
                        }
                    }, 1);
                }
            }
        }
        
        // Only update after a short delay to prevent visual glitches
        plugin.getFoliaLib().getScheduler().runAtEntityLater(player, () -> {
            if (player.isOnline()) {
                playersActiveShopDisplayTag.put(player.getUniqueId(), shopSignLocation);
            }
        }, 2);
    }

    private List<Location> getUnloadedShopsByChunk(String chunkKey){
        return storage.getUnloadedShopsByChunk(chunkKey);
    }

    /**
     * Gets the total number of shops.
     *
     * @return total number of shops
     */
    public int getNumberOfShops() {
        return storage.getNumberOfShops();
    }

    /**
     * Gets the number of shops owned by the specified player.
     *
     * @param player The player
     * @return number of shops owned by the player
     */
    public int getNumberOfShops(Player player) {
        return getShopLocations(player.getUniqueId()).size();
    }

    /**
     * Gets the number of shops owned by the player with the specified UUID.
     *
     * @param playerUUID The player's UUID
     * @return number of shops owned by the player
     */
    public int getNumberOfShops(UUID playerUUID) {
        return getShopLocations(playerUUID).size();
    }

    /**
     * Gets the number of shops of the specified type.
     *
     * @param shopType The ShopRevanced type
     * @return number of shops with the specified type
     */
    public int getNumberOfShops(ShopType shopType) {
        return storage.getNumberOfShops(shopType);
    }

    /**
     * Gets the number of shops using the specified display type.
     *
     * @param displayType The display type
     * @return number of shops with the specified display type
     */
    public int getNumberOfShopDisplayTypes(DisplayType displayType) {
        int shopsWithDisplayType = 0;
        for (AbstractShop shop : storage.getAllShops()) {
            if (shop.getDisplay().getType() == displayType) { shopsWithDisplayType++; }
        }
        return shopsWithDisplayType;
    }

    /**
     * Gets counts of shops grouped by container type.
     *
     * @return map of container type names to counts
     */
    public Map<String, Integer> getShopContainerCounts() {
        return storage.getShopContainerCounts();
    }

    /**
     * Removes all ShopRevanced displays for the specified player.
     * <p>
     * Only iterates shops the player actually has active displays for,
     * tracked via {@link #playersWithActiveShopDisplays}, instead of
     * scanning every shop on the server. When {@code player} is {@code null}
     * (e.g. during {@code onDisable}), falls back to all shops.
     *
     * @param player The player, or null to remove all displays for all players
     */
    public void removeAllDisplays(Player player) {
        if (player != null) {
            HashSet<Location> activeDisplays = playersWithActiveShopDisplays.get(player.getUniqueId());
            if (activeDisplays != null) {
                for (Location displayLoc : new HashSet<>(activeDisplays)) {
                    AbstractShop shop = getShop(displayLoc);
                    if (shop != null) {
                        shop.getDisplay().remove(player);
                    }
                }
                playersWithActiveShopDisplays.remove(player.getUniqueId());
            }
            return;
        }
        // null player: full cleanup (e.g. onDisable)
        for (AbstractShop shop : storage.getAllShops()) {
            shop.getDisplay().remove(null);
        }
    }

    /**
     * Removes legacy display entities.
     * <p>
     * Instead of scanning every entity in every world (O(worlds × entities)),
     * only cleans up display entities belonging to shops we track, plus signs
     * for shops in loaded chunks. Orphaned legacy entities from old plugin
     * versions are handled by normal display lifecycle management rather than
     * a full server-wide entity scan.
     */
    public void removeLegacyDisplays(){
        // Clean up signs for all shops in loaded chunks only
        for (AbstractShop shop : storage.getAllShops()) {
            if (UtilMethods.isChunkLoaded(shop.getChestLocation())) {
                shop.updateSign();
            }
        }
        // Clean up display entities for all shops (their own remove() handles entity cleanup)
        for (AbstractShop shop : storage.getAllShops()) {
            shop.getDisplay().remove(null);
        }
    }

    /**
     * Saves the shops for a player.
     * 
     * @param player The UUID of the player to save the shops for.
     * @return The number of shops saved.
     * 1+: Total number of shops saved for player
     * 0:  No shops need updating (file was not touched)
     * -1: No shops for player exist (file was deleted)
     * -2: Failed to save new ShopRevanced file, left original file intact
     * -3: Backup file exists, but needs to be manually restored
     * -5: Critical error, total data loss for player, all files are missing
     */
    private boolean immediateShutdown = false;
    /**
     * Saves shops for the specified player.
     *
     * @param player The player's UUID
     * @return result code indicating save status
     */
    public int saveShops(final UUID player){ return saveShops(player, false); }

    /**
     * Saves shops for the specified player.
     *
     * @param player The player's UUID
     * @param force Whether to force save even if no shops need updating
     * @return result code indicating save status
     */
    public int saveShops(final UUID player, boolean force){
        // If the plugin is in immediate shutdown mode, skip saving any new files to protect against data loss
        if (this.immediateShutdown) return -5;

        // Check if any of the players shops want to be saved
        String playerName = player == this.getAdminUUID() ? "admin" : plugin.getServer().getOfflinePlayer(player).getName();
        int numWantingToUpdate = numShopsNeedSave(player);
        if (!force && numWantingToUpdate == 0 && getNumberOfShops(player) > 0) {
            plugin.getLogger().trace("save shops for player (" + playerName + ") was called, but no shops for player need updating! " + player.toString());
            return 0;
        }

        // There are shops that need to be saved, so go ahead and save the file!
        plugin.getLogger().debug("attempting to save shops for player " + playerName + " (" + player.toString() + ") isAdmin: " + (player == ShopRevanced.getPlugin().getShopRevancedHandler().getAdminUUID()));
        File currentFile = null;
        try {

            File fileDirectory = new File(plugin.getDataFolder(), "Data");
            if (!fileDirectory.exists())
                fileDirectory.mkdir();

            String owner = null;
            if(player.equals(adminUUID)) {
                owner = "admin";
                currentFile = new File(fileDirectory + "/admin.yml");
            }
            else {
                owner = player.toString();
                currentFile = new File(fileDirectory + "/" + player.toString() + ".yml");
            }

            plugin.getLogger().trace("    current file " + currentFile);
            if (saveLoad.hasLoadFailure(currentFile)) {
                plugin.getLogger().warning("Refusing to save " + currentFile.getName()
                        + " because its previous load failed; the source file will be retained.");
                return -2;
            }

            // We will build the YAML in-memory and write via a temp file to avoid data loss.
            YamlConfiguration config = new YamlConfiguration();
            plugin.getLogger().trace("    preparing yaml for " + currentFile);

            List<AbstractShop> shopList = getShops(player);
            if (shopList.isEmpty()) {
                currentFile.delete();
                plugin.getLogger().debug("    no shops exist for player (" + playerName + "), deleting file... " + currentFile);
                return -1;
            }

            int shopNumber = 0;
            for (AbstractShop shop : shopList) {
                //this is to remove a bug that caused one ShopRevanced to be saved to multiple files at one point
                if(!shop.getOwnerUUID().equals(player))
                    continue;

                //don't save shops that are not initialized with items
                if (shop.isInitialized()) {
                    shopNumber++;
                    config.set("shops." + owner + "." + shopNumber + ".id", shop.getId().toString());
                    config.set("shops." + owner + "." + shopNumber + ".location", locationToString(shop.getSignLocation()));
                    if(shop.getFacing() != null)
                        config.set("shops." + owner + "." + shopNumber + ".facing", shop.getFacing().toString());
                    config.set("shops." + owner + "." + shopNumber + ".price", shop.getPrice());
                    if(shop.getType() == ShopType.COMBO){
                        config.set("shops." + owner + "." + shopNumber + ".priceSell", ((ComboShop)shop).getPriceSell());
                    }
                    config.set("shops." + owner + "." + shopNumber + ".amount", shop.getAmount());
                    String type = "";
                    if (shop.isAdmin())
                        type = "admin ";
                    type = type + shop.getType().toString();
                    config.set("shops." + owner + "." + shopNumber + ".type", type);
                    if(shop.getDisplay().getType() != null) {
                        config.set("shops." + owner + "." + shopNumber + ".displayType", shop.getDisplay().getType().toString());
                    }
                    else{ //not sure why I have to do this but if I don't it will be set to LARGE_ITEM for some reason (I cannot find right now)
                        config.set("shops." + owner + "." + shopNumber + ".displayType", null);
                    }
                    //only write the variable if true
                    if(shop.isFakeSign()){
                        config.set("shops." + owner + "." + shopNumber + ".fakeSign", shop.isFakeSign());
                    }

                    config.set("shops." + owner + "." + shopNumber + ".stock", shop.getStock());

                    ItemStack itemStack = shop.getItemStack();
                    itemStack.setAmount(1);
                    if(shop.getType() == ShopType.GAMBLE)
                        itemStack = new ItemStack(Material.AIR);
                    config.set("shops." + owner + "." + shopNumber + ".item", itemStack);
                    if (shop.getType() != ShopType.GAMBLE && shop.getPendingHeadOwner() != null) {
                        config.set("shops." + owner + "." + shopNumber + ".itemHeadOwner", shop.getPendingHeadOwner().toString());
                    }

                    if (shop.getType() == ShopType.BARTER) {
                        ItemStack barterItemStack = shop.getSecondaryItemStack();
                        barterItemStack.setAmount(1);
                        config.set("shops." + owner + "." + shopNumber + ".itemBarter", barterItemStack);
                        if (shop.getPendingBarterHeadOwner() != null) {
                            config.set("shops." + owner + "." + shopNumber + ".itemBarterHeadOwner", shop.getPendingBarterHeadOwner().toString());
                        }
                    }

                    shop.setNeedsSave(false);
                }
                else {
                    plugin.getLogger().debug("    ShopRevanced " + shop + " is not initialized, skipping...");
                }
            }
            
            // Only generate the stringified config for logging if spam logging is enabled
            if (plugin.getLogger().isLevelEnabled(ShopRevancedLogger.SPAM)) {
                plugin.getLogger().spam("    built config to save... \n" + config.saveToString());
            }
            
            // ---------- Safe file write ----------
            Path targetPath = currentFile.toPath();
            Path tempFile = Files.createTempFile(targetPath.getParent(), owner + "_", ".tmp");
            config.save(tempFile.toFile());
            try {
                // Atomic moves are very safe, so we use them if possible
                Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                plugin.getLogger().helpful("Saved " + shopNumber + " Shops for Player " + playerName + " to file: " + currentFile);
                return shopNumber;
            } catch (Error | Exception ex) {
                plugin.getLogger().debug("Error during atomic move", ex);
                plugin.getLogger().debug("Filesystem does not support atomic move; using manual two-step replacement with backup...");
                // Filesystem does not support atomic move; use manual two-step replacement with backup
                Path backupPath = targetPath.resolveSibling(targetPath.getFileName().toString() + ".bak");
                try {
                    if (Files.exists(targetPath)) {
                        plugin.getLogger().debug("Backing up existing ShopRevanced file for " + playerName + " from (" + targetPath + ") to (" + backupPath + ")...");
                        Files.move(targetPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
                        plugin.getLogger().debug("Successfully backed up existing ShopRevanced file for " + playerName + " from (" + targetPath + ") to (" + backupPath + ")");
                    }
                    plugin.getLogger().debug("Moving new ShopRevanced file for " + playerName + " from (" + tempFile + ") to (" + targetPath + ")");
                    Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
                    plugin.getLogger().debug("Successfully moved new ShopRevanced file for " + playerName + " from (" + tempFile + ") to (" + targetPath + ")!");
                    // New file written successfully – delete backup
                    if (Files.exists(backupPath)) {
                        plugin.getLogger().debug("Deleting temporary backup of old ShopRevanced file for " + playerName + " from (" + backupPath + ")");
                        Files.deleteIfExists(backupPath);
                        plugin.getLogger().debug("Successfully deleted temporary backup of old ShopRevanced file for " + playerName + " from (" + backupPath + ")!");
                    }

                    plugin.getLogger().helpful("Saved " + shopNumber + " Shops for Player " + playerName + " to file: " + currentFile);
                    return shopNumber;
                } catch (Error | Exception moveEx) {
                    // Attempt to restore from backup on failure
                    plugin.getLogger().severe("Critical error writing updated ShopRevanced file for (" + playerName + ") to (" + targetPath + ")! This issue should not be ignored! Error message: " + moveEx.getMessage());
                    try {
                        if (Files.exists(targetPath)) {
                            plugin.getLogger().warning("Original file was left untouched. Player ShopRevanced updates were not saved!" );
                        } else if (Files.exists(backupPath)) {
                            plugin.getLogger().warning("Restoring backup player ShopRevanced file for " + playerName + " from (" + backupPath + ") to (" + targetPath + ")");
                            Files.move(backupPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
                            plugin.getLogger().info("Successfully restored backup player ShopRevanced file for " + playerName + " from (" + backupPath + ") to (" + targetPath + ")!");
                        }
                    } catch (Error | Exception restoreEx) {
                        plugin.getLogger().severe("Failed to restore backup player ShopRevanced file for " + playerName + " from (" + backupPath + ") to (" + targetPath + ")! Exception: " + restoreEx.getMessage());
                    }
                    // Double check that the file was restored successfully and/or the current state of the files
                    if (Files.exists(targetPath)) {
                        plugin.getLogger().warning("Original file was left untouched. Player ShopRevanced updates were not saved!" );
                        return -2;
                    }
                    else if (Files.exists(backupPath)) {
                        plugin.getLogger().severe("Failed to restore backup player ShopRevanced file for " + playerName);
                        plugin.getLogger().severe("You will need to manually restore this players backup file from (" + backupPath + ") to (" + targetPath + ")!");
                        return -3;
                    } else {
                        // uh... no files exist somehow? Should never get here, but just in case since this is a critical failure
                        plugin.getLogger().severe("Possible data loss detected! Original file does not exist and Backup file does not exist for player (" + playerName + ")! Original MISSING: (" + targetPath + "), Backup MISSING: (" + backupPath + ")!!!");
                        plugin.getLogger().severe("Do not startup the plugin again until you have traced and fixed the issue! You may delete a new player file with each startup if the issue is not fixed!");
                        // Immediate shutdown of server. Something is very wrong.
                        plugin.getLogger().severe("Shutting down plugin immediately to prevent ShopRevanced save data loss...");
                        Bukkit.getPluginManager().disablePlugin(plugin);
                        this.immediateShutdown = true;
                        return -5;
                    }
                }
            }
        } catch (Error | Exception e){
            // log severe: the player file failed to be generated/saved
            plugin.getLogger().severe("Unable to update/save player ShopRevanced file for (" + playerName + ") at (" + currentFile + ")! Original file was left untouched. Error message: " + e.getMessage());
            // log warning: Are these ShopRevanced files from an older version of the Minecraft? 
            plugin.getLogger().warning("Are these ShopRevanced player files from an older version of the Minecraft? You can run into issues with Item NBT data not migrating correctly if you jump forward/skip too many MC versions at a time. You might be able to fix this error by copying the affected player(s) file(s) to a new test server (you do not have to copy the world, but should if you are able to) and starting up the server in each 'skipped' version of Minecraft with the ShopRevanced plugin's `debug_forceResaveAll` config option set to `true`. This will force a resave of all ShopRevanced files and will update any NBT changes between the last run version of Minecraft and the new one you are trying to use.");
            // log about if they are unable to fix this error they might have to delete the ShopRevanced plugin data folder to start fresh
            plugin.getLogger().severe("If you are unable to fix this error, you will need to delete or manually fix the affected player ShopRevanced file at (" + currentFile + ") in order to allow them to create new Shops and make this error go away. This will delete all Shops for the player and will require the player to re-add their shops.");
            // log stack trace at debug level
            plugin.getLogger().debug("Stacktrace: ", e);
            return -2;
        }
    }

    /**
     * Saves all shops to disk.
     *
     * @return The number of shops saved
     */
    public int saveAllShops() {
        return saveLoad.saveAllShops();
    }

    /**
     * Converts legacy ShopRevanced save format to new format.
     */
    public void convertLegacyShopSaves(){
        saveLoad.convertLegacyShopSaves();
    }

    /**
     * Loads all shops from disk.
     */
    public void loadShops() {
        saveLoad.loadShops();
    }

    /**
     * Gets the admin UUID.
     *
     * @return the admin UUID
     */
    public UUID getAdminUUID(){
        return adminUUID;
    }


    /**
     * Converts a location to a string representation.
     *
     * @param loc The location
     * @return string representation of the location
     */
    private String locationToString(Location loc) {
        String worldName = loc.getWorld() == null ? "unknown_world" : loc.getWorld().getName();
        return worldName + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    /**
     * Checks if a block is a chest/container that can be used for shops.
     *
     * @param b The block
     * @return true if the block is a valid ShopRevanced container
     */
    public boolean isChest(Block b){
        return plugin.getEnabledContainers().contains(b.getType());
    }

    /**
     * Checks if an item passes the item list filter.
     *
     * @param is The item stack
     * @return true if the item is allowed
     */
    public boolean passesItemListCheck(ItemStack is){
        return itemListManager.passesItemListCheck(is);
    }

    /**
     * Adds all items from the inventory to the item list.
     *
     * @param inventory The inventory to add items from
     */
    public void addInventoryToItemList(Inventory inventory){
        itemListManager.addInventoryToItemList(inventory);
    }

    /**
     * Removes all items from the inventory from the item list.
     *
     * @param inventory The inventory to remove items from
     */
    public void removeInventoryFromItemList(Inventory inventory){
        itemListManager.removeInventoryFromItemList(inventory);
    }

    /**
     * Initializes the item list from configuration.
     */
    public void initItemList(){
        itemListManager.initItemList();
    }

    /**
     * Saves the item list to configuration.
     */
    public void saveItemList(){
        itemListManager.saveItemList();
    }

    /**
     * Checks if a player is within the specified distance of a chunk
     * 
     * @param player The player to check
     * @param chunk The chunk to check against
     * @param maxDistance The maximum distance in blocks
     * @return True if the player is near the chunk
     */
    private boolean isPlayerNearChunk(Player player, Chunk chunk, double maxDistance) {
        if (!player.getWorld().equals(chunk.getWorld())) {
            return false;
        }
        
        // Get chunk boundaries
        int minX = chunk.getX() << 4;
        int minZ = chunk.getZ() << 4;
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        
        // Get player location
        Location playerLoc = player.getLocation();
        int playerX = playerLoc.getBlockX();
        int playerZ = playerLoc.getBlockZ();
        
        // Calculate minimum distance to chunk border
        double distance;
        
        // Player is outside chunk on X axis
        if (playerX < minX) {
            distance = minX - playerX;
        } else if (playerX > maxX) {
            distance = playerX - maxX;
        } else {
            // Player is within chunk X range
            distance = 0;
        }
        
        // Player is outside chunk on Z axis
        if (playerZ < minZ) {
            double zDistance = minZ - playerZ;
            distance = Math.sqrt(distance * distance + zDistance * zDistance);
        } else if (playerZ > maxZ) {
            double zDistance = playerZ - maxZ;
            distance = Math.sqrt(distance * distance + zDistance * zDistance);
        }
        
        return distance <= maxDistance;
    }
    
    /**
     * Rebuilds all ShopRevanced displays in a chunk for nearby players
     * Called after a chunk has been loaded to ensure displays are shown
     * 
     * @param chunk The chunk that was loaded
     */
    public void rebuildDisplaysInChunk(Chunk chunk) {
        // Get ShopRevanced locations in this chunk
        String chunkKey = UtilMethods.getChunkKey(chunk);
        List<Location> shopLocations = getShopLocations(chunkKey);
        
        // Only proceed if this chunk has shops
        if (shopLocations.isEmpty()) {
            return;
        }
        
        // Process for all players who might be able to see shops in this chunk
        for (Player player : chunk.getWorld().getPlayers()) {
            if (isPlayerNearChunk(player, chunk, plugin.getMaxShopDisplayDistance())) {
                plugin.getLogger().debug("Rebuilding ShopRevanced displays for " + player.getName() + " in chunk " + chunkKey);
                
                // Force a refresh so a stationary player standing at a newly-loaded shop sees its
                // display immediately, instead of waiting for the movement-triggered processor.
                forceProcessShopDisplaysNearPlayer(player);
            }
        }
    }

}






