package com.theflood424k.shoprevanced.display;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.util.ArmorStandData;
import com.theflood424k.shoprevanced.util.DisplayUtil;
import com.theflood424k.shoprevanced.util.ShopRevancedMessage;
import com.theflood424k.shoprevanced.util.UtilMethods;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Paper entity-backed ShopRevanced display.
 *
 * <p>The main display is shared by all viewers of a ShopRevanced. Every main entity is
 * created hidden by default and is revealed with Paper's per-player visibility
 * API. Tags are intentionally player-specific entities.</p>
 */
public abstract class AbstractDisplay {

    protected final Location shopSignLocation;
    protected volatile DisplayType type;

    private final Object sharedLock = new Object();
    private final Object tagLock = new Object();

    private final Set<UUID> visiblePlayers = ConcurrentHashMap.newKeySet();
    private final ConcurrentMap<UUID, Set<Entity>> tagEntities = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, TagRequest> pendingTagRequests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> playerTagEpochs = new ConcurrentHashMap<>();

    private volatile SharedGeneration sharedGeneration;
    private long sharedGenerationCounter;
    private long globalTagEpoch;

    /**
     * Creates a display bound to one shop's sign location.
     *
     * @param shopSignLocation location of the shop's sign, stored as a defensive
     *                         clone and used to resolve the owning shop and its world
     */
    public AbstractDisplay(Location shopSignLocation) {
        this.shopSignLocation = shopSignLocation == null ? null : shopSignLocation.clone();
    }

    /**
     * Reports whether this display may create or modify entities.
     *
     * <p>The base implementation is always enabled; subclasses can override to
     * gate display work behind their own lifecycle.</p>
     *
     * @return {@code true} unless a subclass disables this display
     */
    public boolean isEnabled() {
        return true;
    }

    /**
     * Checks the load state of the chunk containing the shop sign.
     *
     * @return {@code true} when the sign location is set and its chunk is currently loaded
     */
    public boolean isChunkLoaded() {
        return shopSignLocation != null && UtilMethods.isChunkLoaded(shopSignLocation);
    }

    /**
     * Reveals this ShopRevanced's shared display to one player, or to every eligible
     * player in the ShopRevanced world when {@code player} is {@code null}.
     */
    public void spawn(Player player) {
        if (!isEnabled() || shopSignLocation == null || shopSignLocation.getWorld() == null) {
            return;
        }

        AbstractShop shop = getShop();
        if (shop == null || shop.getItemStack() == null || shop.getChestLocation() == null) {
            return;
        }

        if (player != null) {
            if (!player.isOnline() || !isSameWorld(player)) {
                return;
            }
            visiblePlayers.add(player.getUniqueId());
        } else {
            for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
                if (onlinePlayer.isOnline() && isSameWorld(onlinePlayer)) {
                    visiblePlayers.add(onlinePlayer.getUniqueId());
                }
            }
        }

        DisplayType displayType = getType();
        if (displayType == null) {
            displayType = ShopRevanced.getPlugin().getDisplayType();
        }

        ensureSharedDisplay(displayType, shop);

        SharedGeneration generation = sharedGeneration;
        if (generation != null && generation.complete) {
            if (player == null) {
                revealSharedGeneration(generation);
            } else {
                revealSharedEntity(generation, player);
            }
        }
    }

    /**
     * Removes one player's tag entities and visibility exception. Shared main
     * entities remain available to other viewers. Passing {@code null} destroys
     * the shared main entities and all tags for every viewer.
     */
    public void remove(Player player) {
        try {
            removeDisplayEntities(player, false);
            removeDisplayEntities(player, true);
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to remove display entities: " + exception.getMessage());
        }
    }

    /**
     * Explicit logout/player-cleanup entry point. This is equivalent to
     * {@link #remove(Player)} and never destroys shared entities needed by
     * other players.
     */
    public void removePlayer(Player player) {
        remove(player);
    }

    /**
     * Removes main display visibility for a player, or all shared entities when
     * {@code player} is {@code null}. When {@code onlyDisplayTags} is true, only
     * that player's tags (or all tags for {@code null}) are removed.
     */
    public void removeDisplayEntities(Player player, boolean onlyDisplayTags) {
        if (!isEnabled()) {
            return;
        }

        try {
            if (onlyDisplayTags) {
                removeTagEntities(player);
            } else if (player == null) {
                removeSharedEntities();
            } else {
                removePlayerVisibility(player);
            }
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to remove display entities: " + exception.getMessage());
        }
    }

    /** Returns whether this display has been requested for the player. */
    public boolean hasActiveDisplay(Player player) {
        return player != null && visiblePlayers.contains(player.getUniqueId());
    }

    /** Returns whether the player currently owns visible tag entities or a pending tag request. */
    public boolean hasActiveDisplayTags(Player player) {
        return player != null && displayTagsVisible(player);
    }

    /**
     * Replaces the shared main-entity generation when the requested type is not
     * already live, removing the previous generation's entities and scheduling the
     * build on the region that owns the shop chest. A failed schedule marks the
     * generation complete but failed so later calls can retry.
     *
     * @param displayType display type the shared generation should render
     * @param shop        shop whose chest and items define the entity layout
     */
    private void ensureSharedDisplay(DisplayType displayType, AbstractShop shop) {
        SharedGeneration previous;
        SharedGeneration next;

        synchronized (sharedLock) {
            SharedGeneration current = sharedGeneration;
            if (current != null && current.displayType == displayType && !current.failed) {
                return;
            }

            previous = current;
            next = new SharedGeneration(++sharedGenerationCounter, displayType);
            sharedGeneration = next;
        }

        if (previous != null) {
            removeEntities(previous.entities);
        }

        if (displayType == DisplayType.NONE) {
            next.complete = true;
            next.expectedEntityCount = 0;
            return;
        }

        Location chestLocation = shop.getChestLocation().clone();
        boolean sched = executeAtLocation(chestLocation, () -> buildSharedGeneration(next, shop));
        if (!sched) {
            next.complete = true;
            next.failed = true;
        }
    }

    /**
     * Runs on the chest's owning region thread: computes the spawn specs for the
     * generation, schedules each spawn on the region owning its entity location,
     * and marks the generation complete (or failed) once every spawn attempt has
     * finished. Abandoned generations have their partial entities removed.
     *
     * @param generation generation being built; silently dropped if superseded
     * @param shop       shop supplying items, facing, and chest location
     */
    private void buildSharedGeneration(SharedGeneration generation, AbstractShop shop) {
        if (!isCurrentGeneration(generation)) {
            return;
        }

        List<MainEntitySpec> specs;
        try {
            specs = createMainEntitySpecs(shop, generation.displayType);
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to prepare ShopRevanced display entities: " + exception.getMessage());
            generation.complete = true;
            generation.failed = true;
            return;
        }

        generation.expectedEntityCount = specs.size();
        if (specs.isEmpty()) {
            generation.complete = true;
            revealSharedGeneration(generation);
            return;
        }

        AtomicInteger remaining = new AtomicInteger(specs.size());
        for (MainEntitySpec spec : specs) {
            if (!isCurrentGeneration(generation)) {
                removeEntities(generation.entities);
                return;
            }

            Location entityLocation = spec.location.clone();
            if (!executeAtLocation(entityLocation, () -> {
                try {
                    if (!isCurrentGeneration(generation)) {
                        return;
                    }

                    Entity entity = spawnMainEntity(spec);
                    if (entity != null) {
                        generation.entities.add(entity);
                    }
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        generation.complete = true;
                        revealSharedGeneration(generation);
                    }
                }
            })) {
                if (remaining.decrementAndGet() == 0) {
                    generation.complete = true;
                    revealSharedGeneration(generation);
                }
            }
        }
    }

    /**
     * Stale-check for asynchronous shared-display work.
     *
     * @param generation generation whose liveness is being tested
     * @return {@code true} only while {@code generation} is still the live shared generation
     */
    private boolean isCurrentGeneration(SharedGeneration generation) {
        return sharedGeneration == generation;
    }

    /**
     * Computes the entity specs for one shared display generation: floating item
     * drops (sale plus barter), armor-stand props for the large-item and glass-case
     * types, or an item frame attached to the shop front.
     *
     * @param shop        shop whose items, facing, and chest location drive the layout
     * @param displayType display type to render
     * @return spawn specs for this generation; empty for {@link DisplayType#NONE}
     */
    private List<MainEntitySpec> createMainEntitySpecs(AbstractShop shop, DisplayType displayType) {
        List<MainEntitySpec> specs = new ArrayList<>();

        ItemStack item = shop.getItemStack().clone();
        item.setAmount(1);
        ItemStack barterItem = null;
        if (shop.getSecondaryItemStack() != null) {
            barterItem = shop.getSecondaryItemStack().clone();
            barterItem.setAmount(1);
        }

        switch (displayType) {
            case NONE -> {
                // No main entities.
            }
            case ITEM -> {
                Location itemLocation = getItemDropLocation(shop, false);
                if (itemLocation != null) {
                    specs.add(MainEntitySpec.item(itemLocation, item));
                }
                if (barterItem != null) {
                    Location barterLocation = getItemDropLocation(shop, true);
                    if (barterLocation != null) {
                        specs.add(MainEntitySpec.item(barterLocation, barterItem));
                    }
                }
            }
            case LARGE_ITEM -> {
                if (shop.getFacing() != null) {
                    Location leftLocation = shop.getChestLocation().clone().add(0, 1, 0);
                    leftLocation.add(getLargeItemBarterOffset(shop, false));
                    specs.add(MainEntitySpec.armorStand(
                            DisplayUtil.getArmorStandData(item, leftLocation, shop.getFacing(), false)));

                    if (barterItem != null) {
                        Location rightLocation = shop.getChestLocation().clone().add(0, 1, 0);
                        rightLocation.add(getLargeItemBarterOffset(shop, true));
                        specs.add(MainEntitySpec.armorStand(
                                DisplayUtil.getArmorStandData(barterItem, rightLocation, shop.getFacing(), false)));
                    }
                }
            }
            case GLASS_CASE -> {
                if (shop.getFacing() != null) {
                    Location caseLocation = shop.getChestLocation().clone().add(0, 1, 0);
                    specs.add(MainEntitySpec.armorStand(
                            DisplayUtil.getArmorStandData(new ItemStack(Material.GLASS), caseLocation, shop.getFacing(), true)));
                }

                Location itemLocation = getItemDropLocation(shop, false);
                if (itemLocation != null) {
                    specs.add(MainEntitySpec.item(itemLocation, item));
                }
                if (barterItem != null) {
                    Location barterLocation = getItemDropLocation(shop, true);
                    if (barterLocation != null) {
                        specs.add(MainEntitySpec.item(barterLocation, barterItem));
                    }
                }
            }
            case ITEM_FRAME -> {
                if (barterItem == null) {
                    Location frameLocation = getItemFrameLocation(shop);
                    if (frameLocation != null) {
                        specs.add(MainEntitySpec.itemFrame(
                                frameLocation,
                                shop.getItemStack(),
                                shop.getFacing(),
                                ShopRevanced.getPlugin().getGlowingItemFrame()));
                    }
                }
            }
        }

        return specs;
    }

    /**
     * Resolves where an item-frame display attaches: the block above the chest, or
     * the adjacent block on the shop-facing side when the block above is intrusive.
     * While the chunk is unloaded the block types cannot be read, so the position
     * above the chest is assumed.
     *
     * @param shop shop to place the frame on
     * @return candidate frame location, or {@code null} when the shop has no chest location
     */
    private Location getItemFrameLocation(AbstractShop shop) {
        Location chestLocation = shop.getChestLocation();
        if (chestLocation == null) {
            return null;
        }

        if (!isChunkLoaded()) {
            return chestLocation.clone().add(0, 1, 0);
        }

        Block aboveShop = chestLocation.getBlock().getRelative(BlockFace.UP);
        Location frameLocation = aboveShop.getLocation();
        if (!UtilMethods.materialIsNonIntrusive(aboveShop.getType())) {
            if (shop.getFacing() == null) {
                return frameLocation;
            }
            frameLocation = aboveShop.getRelative(shop.getFacing()).getLocation();
        }
        return frameLocation;
    }

    /**
     * Spawns the entity described by one spec in its own world and applies the
     * kind-specific configuration. Callers must already run on the region thread
     * that owns {@code spec.location}; failures are logged and reported as {@code null}.
     *
     * @param spec entity description produced by {@link #createMainEntitySpecs}
     * @return the spawned entity, or {@code null} when the location is invalid or spawning failed
     */
    private Entity spawnMainEntity(MainEntitySpec spec) {
        if (spec.location == null || spec.location.getWorld() == null) {
            return null;
        }

        try {
            return switch (spec.kind) {
                case ITEM -> {
                    Item item = spec.location.getWorld().dropItem(spec.location, spec.itemStack);
                    configureItem(item, spec.itemStack);
                    yield item;
                }
                case ARMOR_STAND -> spec.location.getWorld().spawn(spec.location, ArmorStand.class,
                        armorStand -> configureArmorStand(armorStand, spec.armorStandData));
                case ITEM_FRAME -> spec.location.getWorld().spawn(spec.location, ItemFrame.class,
                        itemFrame -> configureItemFrame(itemFrame, spec.itemStack, spec.facing));
                case GLOW_ITEM_FRAME -> spec.location.getWorld().spawn(spec.location, GlowItemFrame.class,
                        itemFrame -> configureItemFrame(itemFrame, spec.itemStack, spec.facing));
            };
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to spawn ShopRevanced display entity: " + exception.getMessage());
            return null;
        }
    }

    /**
     * Turns a dropped {@link Item} entity into a permanent, motionless display
     * item that neither players nor mobs can pick up.
     *
     * @param item      item entity being configured
     * @param itemStack stack shown by the entity
     */
    private void configureItem(Item item, ItemStack itemStack) {
        item.setItemStack(itemStack);
        item.setUnlimitedLifetime(true);
        item.setWillAge(false);
        item.setPickupDelay(Integer.MAX_VALUE);
        item.setCanPlayerPickup(false);
        item.setCanMobPickup(false);
        item.setVelocity(new Vector());
        configureBaseEntity(item);
    }

    /**
     * Hides and mutes an armor stand, applies the pose, rotation, and equipment
     * from {@code data}, and marks it as this plugin's display entity so it can be
     * recognized and cleaned up later.
     *
     * @param armorStand armor stand being configured
     * @param data       size, rotation, pose, and equipment values for the stand
     */
    private void configureArmorStand(ArmorStand armorStand, ArmorStandData data) {
        armorStand.setVisible(false);
        armorStand.setBasePlate(false);
        armorStand.setMarker(true);
        armorStand.setGravity(false);
        armorStand.setPersistent(false);
        armorStand.setInvulnerable(true);
        setVisibleByDefault(armorStand, false);
        armorStand.setCanMove(false);
        armorStand.setCanTick(false);
        armorStand.setAI(false);
        armorStand.setCollidable(false);
        armorStand.setCanPickupItems(false);
        armorStand.setCustomNameVisible(false);
        armorStand.setSilent(true);
        armorStand.setSmall(data.isSmall());
        armorStand.setRotation((float) data.getYaw(), 0.0f);

        if (data.getRightArmPose() != null) {
            armorStand.setRightArmPose(data.getRightArmPose());
        }

        ItemStack equipment = data.getEquipment();
        if (equipment != null) {
            switch (data.getEquipmentSlot()) {
                case HEAD -> armorStand.getEquipment().setHelmet(equipment);
                case CHEST -> armorStand.getEquipment().setChestplate(equipment);
                case LEGS -> armorStand.getEquipment().setLeggings(equipment);
                case FEET -> armorStand.getEquipment().setBoots(equipment);
                case OFF_HAND -> armorStand.getEquipment().setItemInOffHand(equipment);
                case HAND -> armorStand.getEquipment().setItemInMainHand(equipment);
            }
        }

        PaperDisplayMarker.mark(armorStand);
    }

    /**
     * Fixes an item frame onto the shop front: mounts the item, orients the frame
     * to {@code facing}, and disables interaction, physics, and persistence.
     *
     * @param itemFrame frame entity being configured
     * @param itemStack item mounted in the frame
     * @param facing    block face the frame is attached to; ignored when {@code null}
     */
    private void configureItemFrame(ItemFrame itemFrame, ItemStack itemStack, BlockFace facing) {
        itemFrame.setItem(itemStack);
        if (facing != null) {
            itemFrame.setFacingDirection(facing, true);
        }
        itemFrame.setFixed(true);
        itemFrame.setItemDropChance(0.0f);
        itemFrame.setGravity(false);
        itemFrame.setPersistent(false);
        itemFrame.setInvulnerable(true);
        setVisibleByDefault(itemFrame, false);
        itemFrame.setSilent(true);
        PaperDisplayMarker.mark(itemFrame);
    }

    /**

     * Marks the entity as hidden by default, tolerating server implementations that do not
     * implement {@link Entity#setVisibleByDefault}. Visibility is still granted per-player
     * through {@link #revealSharedEntity}, so a server lacking this method can still reveal
     * displays through the per-player visibility API.
     */
    private static void setVisibleByDefault(Entity entity, boolean visible) {
        try {
            entity.setVisibleByDefault(visible);
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine(
                    "Unable to set default visibility on " + entity.getClass().getSimpleName()
                            + ": " + exception.getMessage());
        }
    }

    /**
     * Applies the shared baseline to every display entity: no gravity,
     * non-persistent, invulnerable, hidden by default, silent, and marked as this
     * plugin's display entity.
     *
     * @param entity entity being configured
     */
    private void configureBaseEntity(Entity entity) {
        entity.setGravity(false);
        entity.setPersistent(false);
        entity.setInvulnerable(true);
        setVisibleByDefault(entity, false);
        entity.setSilent(true);
        PaperDisplayMarker.mark(entity);
    }

    /**
     * Reveals the generation's entities to every tracked player who is still online
     * and in the shop's world. Each reveal is handed off to the entity's own
     * scheduler, so this is safe to call from any region.
     *
     * @param generation generation whose entities should become visible
     */
    private void revealSharedGeneration(SharedGeneration generation) {
        if (!isCurrentGeneration(generation)) {
            return;
        }

        for (UUID playerId : new HashSet<>(visiblePlayers)) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline() && isSameWorld(player)) {
                revealSharedEntity(generation, player);
            }
        }
    }

    /**
     * Schedules {@code player.showEntity(...)} for every entity of the generation
     * on each entity's own scheduler, re-checking staleness, visibility tracking,
     * and online state before the reveal runs.
     *
     * @param generation generation owning the entities to reveal
     * @param player     viewer to reveal the entities to
     */
    private void revealSharedEntity(SharedGeneration generation, Player player) {
        for (Entity entity : new HashSet<>(generation.entities)) {
            executeOnEntity(entity, () -> {
                if (!isCurrentGeneration(generation)
                        || !generation.entities.contains(entity)
                        || !visiblePlayers.contains(player.getUniqueId())
                        || !player.isOnline()) {
                    return;
                }

                try {
                    player.showEntity(ShopRevanced.getPlugin(), entity);
                } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().fine("Unable to reveal ShopRevanced display entity: " + exception.getMessage());
                }
            }, null);
        }
    }

    /**
     * Drops one viewer: forgets the player's visibility record and schedules
     * {@code player.hideEntity(...)} for each shared entity on the entity's own
     * scheduler, skipping entities for viewers who re-registered in the meantime.
     *
     * @param player viewer losing access to the shared entities
     */
    private void removePlayerVisibility(Player player) {
        visiblePlayers.remove(player.getUniqueId());

        SharedGeneration generation = sharedGeneration;
        if (generation == null) {
            return;
        }

        for (Entity entity : new HashSet<>(generation.entities)) {
            executeOnEntity(entity, () -> {
                if (visiblePlayers.contains(player.getUniqueId())) {
                    return;
                }
                try {
                    player.hideEntity(ShopRevanced.getPlugin(), entity);
                } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().fine("Unable to hide ShopRevanced display entity: " + exception.getMessage());
                }
            }, null);
        }
    }

    /**
     * Destroys the shared display for every viewer: clears the live generation and
     * the visibility set under {@code sharedLock}, then removes all of the
     * generation's entities through their own schedulers.
     */
    private void removeSharedEntities() {
        SharedGeneration generation;
        synchronized (sharedLock) {
            generation = sharedGeneration;
            sharedGeneration = null;
            sharedGenerationCounter++;
        }
        visiblePlayers.clear();

        if (generation != null) {
            removeEntities(generation.entities);
        }
    }

    /**
     * Removes every given entity on the scheduler that owns it, tolerating
     * entities that are already gone or cannot be removed.
     *
     * @param entities entities to remove
     */
    private void removeEntities(Set<Entity> entities) {
        for (Entity entity : new HashSet<>(entities)) {
            executeOnEntity(entity, () -> {
                try {
                    entity.remove();
                } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().fine("Unable to remove ShopRevanced display entity: " + exception.getMessage());
                }
            }, null);
        }
    }

    // Display tags

    /**
     * Builds this shop's player-specific floating text tags for one viewer. A
     * {@link TagRequest} guards the work against stale epochs, the tag lines are
     * composed on the region that owns the shop chest, and each tag entity is then
     * scheduled in the region owning its own location. Registers the shop as the
     * player's active display-tag shop and arms the delayed removal task.
     *
     * @param player viewer who should see the shop's tags
     */
    public void showDisplayTags(Player player) {
        if (!isEnabled() || player == null || !player.isOnline() || !isSameWorld(player)) {
            return;
        }

        AbstractShop shop = getShop();
        if (shop == null || !shop.isInitialized() || shop.getChestLocation() == null || shop.getFacing() == null) {
            return;
        }

        long globalEpoch;
        long playerEpoch;
        TagRequest request;
        synchronized (tagLock) {
            if (displayTagsVisible(player)) {
                return;
            }
            globalEpoch = this.globalTagEpoch;
            playerEpoch = playerTagEpochs.getOrDefault(player.getUniqueId(), 0L);
            request = new TagRequest(player.getUniqueId(), globalEpoch, playerEpoch);
            if (pendingTagRequests.putIfAbsent(player.getUniqueId(), request) != null) {
                return;
            }
        }

        Location chestLocation = shop.getChestLocation().clone();
        boolean scheduled = executeAtLocation(chestLocation, () -> {
            try {
                if (!isCurrentTagRequest(player, request)) {
                    return;
                }

                AbstractShop currentShop = getShop();
                if (currentShop == null
                        || !currentShop.isInitialized()
                        || currentShop.getChestLocation() == null
                        || currentShop.getFacing() == null
                        || ShopRevanced.getPlugin().getDisplayTagOption() == DisplayTagOption.NONE) {
                    return;
                }

                List<String> displayTags = ShopRevancedMessage.getDisplayTags(currentShop, currentShop.getType());
                if (displayTags == null || displayTags.isEmpty()) {
                    return;
                }

                Location lowerTagLocation = currentShop.getChestLocation().clone().add(0, 1, 0);
                lowerTagLocation.add(0.5, 0.5, 0.5);
                lowerTagLocation = UtilMethods.pushLocationInDirection(lowerTagLocation, currentShop.getFacing(), 0.2);

                Block displayBlock = lowerTagLocation.getBlock();
                if (isChunkLoaded()) {
                    if (displayBlock.getType() == Material.BARREL
                            || displayBlock.getRelative(BlockFace.DOWN).getType() == Material.BARREL) {
                        lowerTagLocation.add(0, 0.25, 0);
                    }
                    if (currentShop.getChestLocation().clone().add(0, 2, 0).getBlock().getType() != Material.AIR) {
                        lowerTagLocation = UtilMethods.pushLocationInDirection(
                                lowerTagLocation, currentShop.getFacing(), 0.35);
                    }
                }

                List<TagData> tagData = new ArrayList<>();
                double verticalAddition = 0;
                for (int index = displayTags.size() - 1; index >= 0; index--) {
                    Location tagLocation = lowerTagLocation.clone();
                    String tagLine = displayTags.get(index);

                    if (tagLine.contains("[lshift]")) {
                        tagLocation.add(getShiftOffset(currentShop, true, false));
                        tagLine = tagLine.replace("[lshift]", "");
                    }
                    if (tagLine.contains("[rshift]")) {
                        tagLocation.add(getShiftOffset(currentShop, false, true));
                        tagLine = tagLine.replace("[rshift]", "");
                    }

                    tagLocation.add(0, verticalAddition, 0);
                    tagData.add(new TagData(tagLine, tagLocation));
                    verticalAddition += 0.3;
                }

                request.expectedCount = tagData.size();
                for (int index = tagData.size() - 1; index >= 0; index--) {
                    TagData data = tagData.get(index);
                    if (!scheduleTagEntity(player, data.text, data.location, request)) {
                        request.completedCount.incrementAndGet();
                    }
                }
                request.completeIfFinished();

                ShopRevanced.getPlugin().getShopRevancedHandler().addActiveShopDisplayTag(player, shopSignLocation);
                removeDisplayTagsDelayedTask(player);
            } catch (RuntimeException exception) {
                ShopRevanced.getPlugin().getLogger().fine("Unable to create ShopRevanced display tags: " + exception.getMessage());
            } finally {
                if (request.expectedCount == 0) {
                    pendingTagRequests.remove(player.getUniqueId(), request);
                }
            }
        });
        if (!scheduled) {
            pendingTagRequests.remove(player.getUniqueId(), request);
        }
    }

    /**
     * Recreates the tags of every viewer who currently owns tag entities or has a
     * pending tag request, refreshing their content after shop or settings changes.
     */
    public void updateDisplayTags() {
        Set<UUID> playerIds = new HashSet<>(tagEntities.keySet());
        playerIds.addAll(pendingTagRequests.keySet());
        if (playerIds.isEmpty()) {
            return;
        }

        for (UUID playerId : new HashSet<>(playerIds)) {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline() || !isSameWorld(player) || !displayTagsVisible(player)) {
                continue;
            }

            removeDisplayEntities(player, true);
            showDisplayTags(player);
        }
    }

    /**
     * Creates one player-specific floating text entity using the tag epochs current
     * at call time. External entry point that snapshots the epochs under the tag
     * lock and delegates to
     * {@link #createTagEntity(Player, String, Location, long, long)}.
     *
     * @param player   player who will see the tag
     * @param text     tag text in legacy section color-code format
     * @param location where the tag entity should appear
     */
    public void createTagEntity(Player player, String text, Location location) {
        if (!isEnabled() || player == null || text == null || location == null || location.getWorld() == null) {
            return;
        }

        long globalEpoch;
        long playerEpoch;
        synchronized (tagLock) {
            globalEpoch = this.globalTagEpoch;
            playerEpoch = playerTagEpochs.getOrDefault(player.getUniqueId(), 0L);
        }
        createTagEntity(player, text, location, globalEpoch, playerEpoch);
    }

    /**
     * Creates one player-specific floating text entity. This overload is used
     * by the independent ShopRevanced creation display and does not participate in the
     * ShopRevanced tag request lifecycle.
     */
    private void createTagEntity(Player player, String text, Location location, long globalEpoch, long playerEpoch) {
        if (!isCurrentTagRequest(player, globalEpoch, playerEpoch)) {
            return;
        }

        executeAtLocation(location, () -> createTagEntityAtLocation(player, text, location, globalEpoch, playerEpoch));
    }

    /**
     * Schedules one tag entity spawn on the region that owns the tag location and
     * counts the spawn attempt toward the request's completion.
     *
     * @param player   player who will see the tag
     * @param text     tag text to render
     * @param location where the tag entity should appear
     * @param request  tag request this spawn belongs to
     * @return {@code true} when the spawn task was scheduled; a failed schedule is
     *         still counted toward the request's completion by the caller
     */
    private boolean scheduleTagEntity(Player player, String text, Location location, TagRequest request) {
        if (!isCurrentTagRequest(player, request)) {
            return false;
        }

        /** The spawn runs on the region that owns {@code location}. */
        return executeAtLocation(location, () -> {
            try {
                createTagEntityAtLocation(player, text, location, request);
            } finally {
                request.completedCount.incrementAndGet();
                request.completeIfFinished();
            }
        });
    }

    /**
     * Untracked variant used by the standalone creation display: forwards to
     * {@link #createTagEntityAtLocationInternal} with no owning {@link TagRequest}.
     *
     * @param player      player who will see the tag
     * @param text        tag text to render
     * @param location    where the tag entity should appear
     * @param globalEpoch global tag epoch the caller snapshotted
     * @param playerEpoch player tag epoch the caller snapshotted
     */
    private void createTagEntityAtLocation(Player player, String text, Location location,
                                           long globalEpoch, long playerEpoch) {
        createTagEntityAtLocationInternal(player, text, location, globalEpoch, playerEpoch, null, false);
    }

    /**
     * Request-tracked variant: forwards to {@link #createTagEntityAtLocationInternal}
     * with the request's epochs so completion counting applies.
     *
     * @param player   player who will see the tag
     * @param text     tag text to render
     * @param location where the tag entity should appear
     * @param request  tag request this spawn belongs to
     */
    private void createTagEntityAtLocation(Player player, String text, Location location, TagRequest request) {
        createTagEntityAtLocationInternal(
                player, text, location, request.globalEpoch, request.playerEpoch, request, true);
    }

    /**
     * Creates the actual {@link TextDisplay} tag entity. Must run on the region
     * thread that owns {@code location}: validates the request or epochs,
     * deserializes the legacy text, spawns a hidden, centered, non-persistent
     * TextDisplay, registers it under the tag lock or removes it as stale, and
     * finally reveals it to the player on the entity's own scheduler.
     *
     * @param player         player who will see the tag
     * @param text           tag text in legacy section color-code format
     * @param location       where the tag entity should appear
     * @param globalEpoch    global tag epoch the spawn must still match
     * @param playerEpoch    player tag epoch the spawn must still match
     * @param request        owning request when tracked, otherwise {@code null}
     * @param trackedRequest {@code true} to validate against {@code request}'s identity
     */
    private void createTagEntityAtLocationInternal(Player player, String text, Location location,
                                                   long globalEpoch, long playerEpoch, TagRequest request,
                                                   boolean trackedRequest) {
        if (trackedRequest) {
            if (!isCurrentTagRequest(player, request)) {
                return;
            }
        } else if (!isCurrentTagRequest(player, globalEpoch, playerEpoch)) {
            return;
        }

        Component component;
        try {
            component = LegacyComponentSerializer.legacySection().deserialize(text);
        } catch (RuntimeException exception) {
            component = Component.text(text);
        }

        TextDisplay tag;
        try {
            Component tagComponent = component;
            tag = location.getWorld().spawn(location, TextDisplay.class, textDisplay -> {
                textDisplay.text(tagComponent);
                textDisplay.setAlignment(TextDisplay.TextAlignment.CENTER);
                textDisplay.setDefaultBackground(false);
                textDisplay.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                textDisplay.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                textDisplay.setGravity(false);
                textDisplay.setPersistent(false);
                textDisplay.setInvulnerable(true);
                setVisibleByDefault(textDisplay, false);
                textDisplay.setSilent(true);
                PaperDisplayMarker.mark(textDisplay);
            });
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to spawn ShopRevanced display tag: " + exception.getMessage());
            return;
        }

        boolean stale;
        synchronized (tagLock) {
            stale = trackedRequest
                    ? !isCurrentTagRequestLocked(player, request)
                    : !isCurrentTagRequestLocked(player, globalEpoch, playerEpoch);
            if (!stale) {
                tagEntities.computeIfAbsent(player.getUniqueId(), ignored -> ConcurrentHashMap.newKeySet())
                        .add(tag);
            }
        }

        if (stale) {
            removeEntity(tag);
            return;
        }

        executeOnEntity(tag, () -> {
            if (!player.isOnline() || !tagEntities.getOrDefault(player.getUniqueId(), Set.of()).contains(tag)) {
                return;
            }
            try {
                player.showEntity(ShopRevanced.getPlugin(), tag);
            } catch (RuntimeException exception) {
                ShopRevanced.getPlugin().getLogger().fine("Unable to reveal ShopRevanced display tag: " + exception.getMessage());
            }
        }, null);
    }

    /**
     * Invalidates and collects tag entities for removal. With {@code player} set,
     * bumps that player's epoch and drops their entities and pending request; with
     * {@code null}, bumps the global epoch and every player epoch, cancelling all
     * pending requests so in-flight spawns become stale.
     *
     * @param player viewer whose tags should be removed, or {@code null} for every viewer
     */
    private void removeTagEntities(Player player) {
        Set<Entity> entitiesToRemove = new HashSet<>();

        synchronized (tagLock) {
            if (player == null) {
                globalTagEpoch++;
                for (Set<Entity> entities : tagEntities.values()) {
                    entitiesToRemove.addAll(entities);
                }
                tagEntities.clear();
                for (TagRequest request : pendingTagRequests.values()) {
                    request.cancel();
                }
                pendingTagRequests.clear();
                for (UUID playerId : new HashSet<>(playerTagEpochs.keySet())) {
                    playerTagEpochs.put(playerId, playerTagEpochs.get(playerId) + 1);
                }
            } else {
                UUID playerId = player.getUniqueId();
                playerTagEpochs.put(playerId, playerTagEpochs.getOrDefault(playerId, 0L) + 1);
                Set<Entity> entities = tagEntities.remove(playerId);
                if (entities != null) {
                    entitiesToRemove.addAll(entities);
                }
                TagRequest request = pendingTagRequests.remove(playerId);
                if (request != null) {
                    request.cancel();
                }
            }
        }

        for (Entity entity : entitiesToRemove) {
            removeEntity(entity);
        }
    }

    /**
     * Removes one tag entity on the scheduler that owns it; silently ignored when
     * the entity is {@code null} or already gone.
     *
     * @param entity tag entity to remove
     */
    private void removeEntity(Entity entity) {
        if (entity == null) {
            return;
        }
        executeOnEntity(entity, () -> {
            try {
                entity.remove();
            } catch (RuntimeException exception) {
                ShopRevanced.getPlugin().getLogger().fine("Unable to remove ShopRevanced display tag: " + exception.getMessage());
            }
        }, null);
    }

    /**
     * Locking wrapper around the epoch comparison.
     *
     * @param player      player whose tag epoch is compared
     * @param globalEpoch global epoch the caller snapshotted
     * @param playerEpoch player epoch the caller snapshotted
     * @return {@code true} when both epochs still match the current state
     */
    private boolean isCurrentTagRequest(Player player, long globalEpoch, long playerEpoch) {
        synchronized (tagLock) {
            /** Epoch comparison while holding {@code tagLock}. */
            return isCurrentTagRequestLocked(player, globalEpoch, playerEpoch);
        }
    }

    /**
     * Locking wrapper around the request-identity check.
     *
     * @param player  player whose pending request is compared
     * @param request request to validate
     * @return {@code true} when {@code request} is still the player's pending
     *         request and its epochs are current
     */
    private boolean isCurrentTagRequest(Player player, TagRequest request) {
        synchronized (tagLock) {
            /** Request identity check while holding {@code tagLock}. */
            return isCurrentTagRequestLocked(player, request);
        }
    }

    /**
     * Locking wrapper that picks the staleness rule: request identity when the
     * caller tracks a {@link TagRequest}, epochs-only otherwise.
     *
     * @param player         player whose request state is checked
     * @param request        request whose identity or epochs are validated
     * @param trackedRequest {@code true} to compare request identity, {@code false} for epochs only
     * @return {@code true} when the caller's view of the tag state is still current
     */
    private boolean isCurrentTagRequest(Player player, TagRequest request, boolean trackedRequest) {
        synchronized (tagLock) {
            return trackedRequest
                    /** Identity check while holding {@code tagLock}. */
                    ? isCurrentTagRequestLocked(player, request)
                    : isCurrentTagRequestLocked(player, request.globalEpoch, request.playerEpoch);
        }
    }

    /**
     * Epoch-only staleness comparison; the caller must already hold {@code tagLock}.
     *
     * @param player      player whose tag epoch is compared
     * @param globalEpoch global epoch to compare against the live value
     * @param playerEpoch player epoch to compare against the live value
     * @return {@code true} when neither epoch has been bumped since the snapshot
     */
    private boolean isCurrentTagRequestLocked(Player player, long globalEpoch, long playerEpoch) {
        return globalEpoch == this.globalTagEpoch
                && playerEpoch == playerTagEpochs.getOrDefault(player.getUniqueId(), 0L);
    }

    /**
     * Request-identity staleness comparison; the caller must already hold {@code tagLock}.
     *
     * @param player  player whose pending request is compared
     * @param request request to validate against the pending map and current epochs
     * @return {@code true} when {@code request} is still pending for {@code player}
     *         and its epochs are current
     */
    private boolean isCurrentTagRequestLocked(Player player, TagRequest request) {
        return pendingTagRequests.get(player.getUniqueId()) == request
                && isCurrentTagRequestLocked(player, request.globalEpoch, request.playerEpoch);
    }

    /**
     * Reports whether the player currently owns tag entities or has a tag request
     * still pending.
     *
     * @param player viewer to check
     * @return {@code true} when the player has live or in-flight tags
     */
    protected boolean displayTagsVisible(Player player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUniqueId();
        Set<Entity> entities = tagEntities.get(playerId);
        return (entities != null && !entities.isEmpty()) || pendingTagRequests.containsKey(playerId);
    }

    /**
     * Public hook for scheduling this shop's delayed tag cleanup for a viewer;
     * delegates to {@link #removeDisplayTagsDelayedTask(Player)}.
     *
     * @param player viewer whose tags should eventually be removed
     */
    public void addRemoveDisplayTask(Player player) {
        removeDisplayTagsDelayedTask(player);
    }

    /**
     * Schedules tag removal on the player's own entity scheduler 20 ticks out: tags
     * are removed immediately when the player goes offline or looks away, and the
     * task reschedules itself while the player keeps looking toward the shop. The
     * retired callback removes the tags if the player entity is gone by then.
     *
     * @param player viewer whose tags should be cleaned up
     */
    protected void removeDisplayTagsDelayedTask(Player player) {
        if (!isEnabled() || player == null) {
            return;
        }

        try {
            EntityScheduler scheduler = player.getScheduler();
            scheduler.execute(ShopRevanced.getPlugin(), () -> {
                if (!player.isOnline() || !displayTagsVisible(player)) {
                    removeDisplayEntities(player, true);
                    return;
                }
                if (playerIsLookingTowardShop(player)) {
                    removeDisplayTagsDelayedTask(player);
                } else {
                    removeDisplayEntities(player, true);
                }
            }, () -> removeDisplayEntities(player, true), 20L);
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to schedule ShopRevanced display tag cleanup: " + exception.getMessage());
        }
    }

    /**
     * Rough view-cone test used to keep tags alive while a player is watching the
     * shop: the player must be within 8 blocks of the sign and looking within about
     * one radian of the display point above the chest. Cross-world or invalid
     * locations count as not looking.
     *
     * @param player viewer to test
     * @return {@code true} when the player appears to be looking at the shop display
     */
    protected boolean playerIsLookingTowardShop(Player player) {
        try {
            if (player.getLocation().distanceSquared(this.shopSignLocation) > 64) {
                return false;
            }
        } catch (IllegalArgumentException | NullPointerException exception) {
            return false;
        }

        AbstractShop shop = getShop();
        if (shop == null || shop.getChestLocation() == null) {
            return false;
        }

        Vector lookDirection = player.getEyeLocation().getDirection();
        Location displayLocation = shop.getChestLocation().clone().add(0.5, 0.9, 0.5);
        Vector blockDirection = displayLocation.subtract(player.getEyeLocation()).toVector().normalize();
        return blockDirection.angle(lookDirection) < 1;
    }

    /**
     * Returns the display type currently shown for this shop.
     *
     * @return the display type, or {@code null} when it has not been resolved yet
     */
    public DisplayType getType() {
        return type;
    }

    /**
     * Resolves the shop this display is bound to via the sign location.
     *
     * @return the owning shop, or {@code null} when no shop exists at that location
     */
    public AbstractShop getShop() {
        return ShopRevanced.getPlugin().getShopRevancedHandler().getShop(this.shopSignLocation);
    }

    /**
     * Changes the display type. With {@code checkDisplayBlock} the change is
     * validated on the chest's region thread first and only applied when the shop
     * has room above it; otherwise the type is applied immediately.
     *
     * @param displayType       type to switch to; ignored when {@code null}
     * @param checkDisplayBlock whether to verify the block above the chest allows the new type
     */
    public void setType(DisplayType displayType, boolean checkDisplayBlock) {
        if (displayType == null) {
            return;
        }

        if (!checkDisplayBlock) {
            this.type = displayType;
            return;
        }

        AbstractShop shop = getShop();
        if (shop == null || shop.getChestLocation() == null) {
            return;
        }

        Location chestLocation = shop.getChestLocation().clone();
        executeAtLocation(chestLocation, () -> {
            if (hasDisplayRoom(shop, displayType)) {
                this.type = displayType;
            }
        });
    }

    /**
     * Checks whether the new display type fits above the chest. Room is only
     * required when moving between {@link DisplayType#NONE} and a type other than
     * the item frame; if the chunk is not loaded the check is skipped optimistically.
     *
     * @param shop        shop being checked
     * @param displayType type the shop would switch to
     * @return {@code true} when the type may be applied
     */
    private boolean hasDisplayRoom(AbstractShop shop, DisplayType displayType) {
        DisplayType oldType = this.type;
        boolean roomRequired = (oldType == DisplayType.NONE && displayType != DisplayType.ITEM_FRAME)
                || (oldType == DisplayType.ITEM_FRAME && displayType != DisplayType.NONE);
        if (!roomRequired || !isChunkLoaded()) {
            return true;
        }

        Block aboveShop = shop.getChestLocation().getBlock().getRelative(BlockFace.UP);
        return UtilMethods.materialIsNonIntrusive(aboveShop.getType());
    }

    /**
     * Advances the shop to its next display type on the region that owns the chest
     * and respawns the display for the given viewer.
     *
     * @param player viewer to respawn the display for, or {@code null} for all viewers
     */
    public void cycleType(Player player) {
        AbstractShop shop = getShop();
        if (shop == null || shop.getChestLocation() == null) {
            return;
        }

        Location chestLocation = shop.getChestLocation().clone();
        executeAtLocation(chestLocation, () -> cycleTypeAtLocation(player, shop));
    }

    /**
     * Picks the next type from the configured display cycle, jumping to a safe type
     * when the block above the chest is blocked (item frame versus none) and
     * skipping item frames on barter shops or where a foreign item frame already
     * occupies the shop front. Applies the choice and respawns the display.
     *
     * @param player viewer to respawn the display for
     * @param shop   shop being cycled; must have a chest location and facing
     */
    private void cycleTypeAtLocation(Player player, AbstractShop shop) {
        if (shop.getFacing() == null) {
            return;
        }

        DisplayType[] cycle = ShopRevanced.getPlugin().getDisplayCycle();
        if (cycle == null || cycle.length == 0) {
            return;
        }

        DisplayType displayType = this.type;
        if (displayType == null) {
            displayType = ShopRevanced.getPlugin().getDisplayType();
        }

        int index = -1;
        boolean blocked = isChunkLoaded()
                && !UtilMethods.materialIsNonIntrusive(
                        shop.getChestLocation().getBlock().getRelative(BlockFace.UP).getType());

        if (displayType == DisplayType.NONE && blocked) {
            for (int cycleIndex = 0; cycleIndex < cycle.length; cycleIndex++) {
                if (cycle[cycleIndex] == DisplayType.ITEM_FRAME) {
                    index = cycleIndex;
                }
            }
            if (index == -1) {
                return;
            }
        } else if (displayType == DisplayType.ITEM_FRAME && blocked) {
            for (int cycleIndex = 0; cycleIndex < cycle.length; cycleIndex++) {
                if (cycle[cycleIndex] == DisplayType.NONE) {
                    index = cycleIndex;
                }
            }
            if (index == -1) {
                return;
            }
        } else {
            index = 0;
            for (int cycleIndex = 0; cycleIndex < cycle.length; cycleIndex++) {
                if (cycle[cycleIndex] == displayType) {
                    index = cycleIndex + 1;
                }
            }
            if (index >= cycle.length) {
                index = 0;
            }
        }

        if (cycle[index] == DisplayType.ITEM_FRAME) {
            boolean skip = shop.getType() == ShopType.BARTER;
            if (!skip) {
                for (Entity entity : shop.getChestLocation().getWorld().getNearbyEntities(
                        getItemDropLocation(shop, false), 1, 1, 1)) {
                    if (entity.getType() == EntityType.ITEM_FRAME
                            && entity instanceof ItemFrame itemFrame
                            && shop.getFacing() != null
                            && itemFrame.getAttachedFace() == shop.getFacing().getOppositeFace()) {
                        skip = true;
                        break;
                    }
                }
            }

            if (skip) {
                index++;
                if (index >= cycle.length) {
                    index = 0;
                }
            }
        }

        this.type = cycle[index];
        this.spawn(player);
        ShopRevanced.getPlugin().getShopRevancedHandler().addActiveShopDisplay(player, this.shopSignLocation);
        shop.setNeedsSave(true);
    }

    /**
     * Horizontal offset for tag lines carrying the {@code [lshift]} or
     * {@code [rshift]} markers, resolved against this display's shop.
     *
     * @param isLeftShift  whether the line is shifted left
     * @param isRightShift whether the line is shifted right
     * @return the offset vector, or a zero vector when the shop cannot be resolved
     */
    public Vector getShiftOffset(boolean isLeftShift, boolean isRightShift) {
        AbstractShop shop = getShop();
        return shop == null ? new Vector() : getShiftOffset(shop, isLeftShift, isRightShift);
    }

    /**
     * Computes the shift offset perpendicular to the shop's facing so a shifted tag
     * line moves toward the viewer's left or right of the shop front.
     *
     * @param shop         shop whose facing drives the axis
     * @param isLeftShift  whether the line is shifted left
     * @param isRightShift whether the line is shifted right
     * @return horizontal offset, zero when the shop has no facing or neither marker applies
     */
    private Vector getShiftOffset(AbstractShop shop, boolean isLeftShift, boolean isRightShift) {
        Vector offset = new Vector(0, 0, 0);
        double space = 0.48;

        if (shop.getFacing() == null) {
            return offset;
        }

        switch (shop.getFacing()) {
            case NORTH -> {
                if (isRightShift) {
                    offset.setX(-space);
                } else if (isLeftShift) {
                    offset.setX(space);
                }
            }
            case EAST -> {
                if (isRightShift) {
                    offset.setZ(-space);
                } else if (isLeftShift) {
                    offset.setZ(space);
                }
            }
            case SOUTH -> {
                if (isRightShift) {
                    offset.setX(space);
                } else if (isLeftShift) {
                    offset.setX(-space);
                }
            }
            case WEST -> {
                if (isRightShift) {
                    offset.setZ(-space);
                } else if (isLeftShift) {
                    offset.setZ(space);
                }
            }
            default -> {
                // No offset.
            }
        }
        return offset;
    }

    /**
     * Lateral offset separating the sale and barter armor-stand props of a barter
     * shop so the two large items sit on opposite sides of the shop front.
     *
     * @param shop         barter shop to offset for; a zero vector for other shop types
     * @param isBarterItem whether the offset is computed for the barter item
     * @return horizontal offset relative to the position above the chest
     */
    private Vector getLargeItemBarterOffset(AbstractShop shop, boolean isBarterItem) {
        Vector offset = new Vector(0, 0, 0);
        double space = 0.24;

        if (shop.getType() == ShopType.BARTER && shop.getFacing() != null) {
            switch (shop.getFacing()) {
                case NORTH -> offset.setX(isBarterItem ? -space : space);
                case EAST -> offset.setZ(isBarterItem ? -space : space);
                case SOUTH -> offset.setX(isBarterItem ? space : -space);
                case WEST -> offset.setZ(isBarterItem ? space : -space);
                default -> {
                    // No offset.
                }
            }
        }
        return offset;
    }

    /**
     * Computes where a floating display item hovers: just above the chest (slightly
     * lower on chest blocks), centered for sale shops and split to either side of
     * the front for barter shops.
     *
     * @param shop         shop to compute the position for
     * @param isBarterItem whether the position is for the barter item
     * @return the display position, or {@code null} when the shop has no facing or chest
     */
    private Location getItemDropLocation(AbstractShop shop, boolean isBarterItem) {
        if (shop == null || shop.getFacing() == null || shop.getChestLocation() == null) {
            return null;
        }

        double dropY = 0.98;
        Material blockType = shop.getChestLocation().getBlock().getType();
        if (blockType == Material.CHEST || blockType == Material.TRAPPED_CHEST) {
            dropY = 0.9;
        }

        double dropX = 0.5;
        double dropZ = 0.5;
        if (shop.getType() == ShopType.BARTER) {
            switch (shop.getFacing()) {
                case NORTH -> dropX = isBarterItem ? 0.3 : 0.7;
                case EAST -> dropZ = isBarterItem ? 0.3 : 0.7;
                case SOUTH -> dropX = isBarterItem ? 0.7 : 0.3;
                case WEST -> dropZ = isBarterItem ? 0.7 : 0.3;
                default -> {
                    // Centered drop.
                }
            }
        }
        return shop.getChestLocation().clone().add(dropX, dropY, dropZ);
    }

    /**
     * Guards all display work against cross-world viewers.
     *
     * @param player player to check
     * @return {@code true} when the player is in the same world as the shop sign
     */
    protected boolean isSameWorld(Player player) {
        return player != null
                && shopSignLocation != null
                && shopSignLocation.getWorld() != null
                && player.getWorld().getUID().equals(shopSignLocation.getWorld().getUID());
    }

    /**
     * Compatibility method retained for callers compiled against the old
     * display API. It now uses public Paper item metadata only.
     */
    public String getItemNameNMS(ItemStack item) {
        if (item == null) {
            return "";
        }

        ItemMeta itemMeta = item.getItemMeta();
        if (itemMeta != null) {
            if (itemMeta.hasDisplayName()) {
                return itemMeta.getDisplayName();
            }
            if (itemMeta.hasItemName()) {
                return itemMeta.getItemName();
            }
        }
        return item.getType().getKey().getKey();
    }

    /**

     * Detects whether the plugin is running on a Folia server using FoliaLib's own
     * implementation-type detection. Paper-family servers (including DivineMC) report
     * {@code PAPER}, not {@code FOLIA}, so their display work is run synchronously
     * instead of being deferred to FoliaLib's schedulers, which do not execute on a
     * non-Folia server.
     *
     * @return true if running on Folia, false on Paper/DivineMC/other
     */
    private boolean isFolia() {
        return ShopRevanced.getPlugin().getFoliaLib() != null
                && ShopRevanced.getPlugin().getFoliaLib().isFolia();
    }

    /**
     * Schedules region-owned work on the Bukkit region scheduler that owns
     * {@code location}, the required context for spawning or inspecting display
     * entities and the blocks around them.
     *
     * @param location region to run the task in
     * @param task     work to execute on that region thread
     * @return {@code true} when the task was scheduled, {@code false} on a null
     *         location or scheduling failure
     */
    private boolean executeAtLocation(Location location, Runnable task) {
        if (location == null || location.getWorld() == null) {
            return false;
        }

        try {
            if (isFolia()) {
                Bukkit.getRegionScheduler().execute(ShopRevanced.getPlugin(), location, task);
            } else {
                // On non-Folia servers FoliaLib's region scheduler does not execute the
                // task, so run it synchronously so the display entity actually spawns.
                task.run();
            }
            return true;
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to schedule ShopRevanced display work: " + exception.getMessage());
            return false;
        }
    }

    /**
     * Schedules work on the scheduler that owns the entity with a one-tick delay.
     * The retired callback runs instead of the task if the entity is removed before
     * execution; scheduling failures are logged and swallowed.
     *
     * @param entity      entity whose region should run the task
     * @param task        work to execute on the entity's region thread
     * @param retiredTask fallback executed when the entity no longer exists
     */
    private void executeOnEntity(Entity entity, Runnable task, Runnable retiredTask) {
        if (entity == null) {
            return;
        }

        try {
            if (isFolia()) {
                entity.getScheduler().execute(ShopRevanced.getPlugin(), task, retiredTask, 1L);
            } else {
                // On non-Folia servers the entity scheduler may not execute the task, so
                // run it synchronously so the display is actually revealed/hidden.
                task.run();
            }
        } catch (RuntimeException exception) {
            ShopRevanced.getPlugin().getLogger().fine("Unable to schedule ShopRevanced display entity work: " + exception.getMessage());
        }
    }

    /**
     * One atomic build attempt of the shared main entities for a display type.
     * Replaced wholesale whenever the requested type changes; entity additions and
     * the completion flags are safe to touch from multiple region threads.
     */
    private static final class SharedGeneration {
        private final long id;
        private final DisplayType displayType;
        private final Set<Entity> entities = ConcurrentHashMap.newKeySet();
        private volatile boolean complete;
        private volatile boolean failed;
        private volatile int expectedEntityCount;

        /**
         * Creates an incomplete generation for the given display type.
         *
         * @param id          monotonically increasing generation counter value
         * @param displayType display type this generation renders
         */
        private SharedGeneration(long id, DisplayType displayType) {
            this.id = id;
            this.displayType = displayType;
        }
    }

    /** Entity kinds a main display spec can describe. */
    private enum MainEntityKind {
        ITEM,
        ARMOR_STAND,
        ITEM_FRAME,
        GLOW_ITEM_FRAME
    }

    /**
     * Immutable description of one main entity to spawn: which kind of entity,
     * where, and the item, pose, or facing data used to configure it.
     */
    private static final class MainEntitySpec {
        private final MainEntityKind kind;
        private final Location location;
        private final ItemStack itemStack;
        private final ArmorStandData armorStandData;
        private final BlockFace facing;

        /**
         * Creates a spec; only the fields relevant to {@code kind} are non-null.
         *
         * @param kind           entity kind to spawn
         * @param location       spawn location
         * @param itemStack      item shown by item and frame specs, otherwise {@code null}
         * @param armorStandData armor-stand pose data, otherwise {@code null}
         * @param facing         attachment face for frame specs, otherwise {@code null}
         */
        private MainEntitySpec(MainEntityKind kind, Location location, ItemStack itemStack,
                              ArmorStandData armorStandData, BlockFace facing) {
            this.kind = kind;
            this.location = location;
            this.itemStack = itemStack;
            this.armorStandData = armorStandData;
            this.facing = facing;
        }

        /**
         * Creates a floating dropped-item spec.
         *
         * @param location  position above the chest to hover the item at
         * @param itemStack item to display
         * @return an {@code ITEM}-kind spec
         */
        private static MainEntitySpec item(Location location, ItemStack itemStack) {
            /** Floating item: no pose or facing data. */
            return new MainEntitySpec(MainEntityKind.ITEM, location, itemStack, null, null);
        }

        /**
         * Creates an armor-stand prop spec (large item or glass case) from prepared
         * armor-stand data.
         *
         * @param armorStandData pose, size, rotation, and equipment for the stand
         * @return an {@code ARMOR_STAND}-kind spec at the data's location
         */
        private static MainEntitySpec armorStand(ArmorStandData armorStandData) {
            /** The armor-stand data supplies pose, size, and location. */
            return new MainEntitySpec(MainEntityKind.ARMOR_STAND, armorStandData.getLocation(), null,
                    armorStandData, null);
        }

        /**
         * Creates an item-frame spec attached to the shop front.
         *
         * @param location  block the frame attaches above or beside
         * @param itemStack item mounted in the frame
         * @param facing    block face the frame is oriented toward
         * @param glowing   whether to spawn a glowing item frame
         * @return a frame spec of the plain or glowing kind
         */
        private static MainEntitySpec itemFrame(Location location, ItemStack itemStack, BlockFace facing,
                                                boolean glowing) {
            /** Glowing frames spawn as their own entity type. */
            return new MainEntitySpec(glowing ? MainEntityKind.GLOW_ITEM_FRAME : MainEntityKind.ITEM_FRAME,
                    location, itemStack, null, facing);
        }
    }

    /**
     * One tag line paired with the resolved spawn location for its entity.
     *
     * @param text     tag line text with shift markers already applied
     * @param location world location the tag entity spawns at
     */
    private record TagData(String text, Location location) {
    }

    /**
     * Per-viewer tag creation lifecycle: pairs the epochs the request was created
     * with a completion counter, so pending-tag state is dropped as soon as every
     * scheduled spawn finishes or the request is cancelled.
     */
    private final class TagRequest {
        private final UUID playerId;
        private final long globalEpoch;
        private final long playerEpoch;
        private final AtomicInteger completedCount = new AtomicInteger();
        private volatile int expectedCount;

        /**
         * Creates a request that is current for the given epochs.
         *
         * @param playerId    viewer the tags belong to
         * @param globalEpoch global tag epoch at creation time
         * @param playerEpoch player tag epoch at creation time
         */
        private TagRequest(UUID playerId, long globalEpoch, long playerEpoch) {
            this.playerId = playerId;
            this.globalEpoch = globalEpoch;
            this.playerEpoch = playerEpoch;
        }

        /**
         * Drops this request from the pending map once every expected tag spawn has
         * been accounted for; a no-op while spawns are still outstanding.
         */
        private void completeIfFinished() {
            if (expectedCount > 0 && completedCount.get() >= expectedCount) {
                pendingTagRequests.remove(playerId, this);
            }
        }

        /**
         * Voids the request so late spawn completions cannot re-register it, and
         * removes it from the pending map immediately.
         */
        private void cancel() {
            expectedCount = 0;
            pendingTagRequests.remove(playerId, this);
        }
    }
}

