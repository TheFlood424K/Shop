package com.theflood424k.shoprevanced.display;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.config.ConfigManager;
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

    public AbstractDisplay(Location shopSignLocation) {
        this.shopSignLocation = shopSignLocation == null ? null : shopSignLocation.clone();
    }

    public boolean isEnabled() {
        return true;
    }

    public boolean isChunkLoaded() {
        return shopSignLocation != null && UtilMethods.isChunkLoaded(shopSignLocation);
    }

    /**
     * Reveals this ShopRevanced's shared display to one player, or to every eligible
     * player in the ShopRevanced world when {@code player} is {@code null}.
     */
    public void spawn(Player player) {
        String playerName = player == null ? "console/all" : player.getName();
        AbstractShop shopForLog = getShop();
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn entry player=" + playerName
            + " shop=" + shopSignLocation
            + " isEnabled=" + isEnabled()
            + " shopType=" + (shopForLog == null ? "null_shop" : shopForLog.getType())
            + " getType=" + getType()
            + " pluginFallbackType=" + ShopRevanced.getPlugin().getDisplayType());

        if (!isEnabled() || shopSignLocation == null || shopSignLocation.getWorld() == null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn skip player=" + playerName + " shop=" + shopSignLocation + " reason=disabled_or_null_sign_or_world");
            return;
        }

        AbstractShop shop = getShop();
        if (shop == null || shop.getItemStack() == null || shop.getChestLocation() == null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn skip player=" + playerName + " shop=" + shopSignLocation + " reason=null_shop_or_itemstack_or_chest");
            return;
        }

        if (player != null) {
            if (!player.isOnline() || !isSameWorld(player)) {
                ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn skip player=" + playerName + " shop=" + shopSignLocation + " reason=player_offline_or_wrong_world");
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
        String typeSource = "shop";
        if (displayType == null) {
            displayType = ShopRevanced.getPlugin().getDisplayType();
            typeSource = "plugin_fallback";
        }
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn resolve player=" + playerName + " shop=" + shopSignLocation
            + " resolvedDisplayType=" + displayType + " typeSource=" + typeSource);

        ensureSharedDisplay(displayType, shop);

        SharedGeneration generation = sharedGeneration;
        if (generation != null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawn generation player=" + playerName + " shop=" + shopSignLocation
                + " generationId=" + generation.id + " complete=" + generation.complete + " failed=" + generation.failed
                + " entityCount=" + generation.entities.size());
        }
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
        boolean result = player != null && visiblePlayers.contains(player.getUniqueId());
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] hasActiveDisplay player=" + (player != null ? player.getName() : "null") + " visiblePlayers=" + visiblePlayers + " result=" + result + " this=" + System.identityHashCode(this));
        return result;
    }

    /** Returns whether the player currently owns visible tag entities or a pending tag request. */
    public boolean hasActiveDisplayTags(Player player) {
        return player != null && displayTagsVisible(player);
    }

    private void ensureSharedDisplay(DisplayType displayType, AbstractShop shop) {
        SharedGeneration previous;
        SharedGeneration next;

        synchronized (sharedLock) {
            SharedGeneration current = sharedGeneration;
            if (current != null && current.displayType == displayType && !current.failed) {
                ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] ensureSharedDisplay shop=" + shopSignLocation
                    + " type=" + displayType + " result=reused_existing_generation id=" + current.id);
                return;
            }

            previous = current;
            next = new SharedGeneration(++sharedGenerationCounter, displayType);
            sharedGeneration = next;
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] ensureSharedDisplay shop=" + shopSignLocation
                + " type=" + displayType + " result=new_generation id=" + next.id);
        }

        if (previous != null) {
            removeEntities(previous.entities);
        }

        if (displayType == DisplayType.NONE) {
            next.complete = true;
            next.expectedEntityCount = 0;
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] ensureSharedDisplay shop=" + shopSignLocation
                + " type=NONE result=complete_empty");
            return;
        }

        // Check if spawn position is blocked and forceDisplayToNoneIfBlocked is enabled.
        // Use getBlockingCheckLocation (not getSpecLocation) for the blocking check.
        // For ITEM displays, getSpecLocation returns a location inside the chest block (y+0.9),
        // while getBlockingCheckLocation correctly returns the block above the chest (y+1).
        Location blockingCheckLocation = getBlockingCheckLocation(shop, displayType);
        Location specLocation = getSpecLocation(shop, displayType);
        if (blockingCheckLocation != null && blockingCheckLocation.getWorld() != null) {
            Block blockAtSpec = blockingCheckLocation.getBlock();
            Material blockingMaterial = blockAtSpec.getType();
            boolean isSolidAtSpec = !UtilMethods.materialIsNonIntrusive(blockingMaterial);
            if (isSolidAtSpec && ShopRevanced.getPlugin().getConfigManager().forceDisplayToNoneIfBlocked()) {
                ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] ensureSharedDisplay shop=" + shopSignLocation
                    + " type=" + displayType + " result=suppressed_blocked"
                    + " specLocation=" + specLocation
                    + " blockingCheckLocation=" + blockingCheckLocation
                    + " blockingMaterial=" + blockingMaterial);
                next.complete = true;
                next.expectedEntityCount = 0;
                return;
            }
        }

        Location chestLocation = shop.getChestLocation().clone();
        boolean sched = executeAtLocation(chestLocation, () -> buildSharedGeneration(next, shop));
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] ensureSharedDisplay shop=" + shopSignLocation
            + " type=" + displayType + " executeAtLocation_scheduled=" + sched);
        if (!sched) {
            next.complete = true;
            next.failed = true;
        }
    }

    private void buildSharedGeneration(SharedGeneration generation, AbstractShop shop) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
            + " generation=" + generation.id + " type=" + generation.displayType + " current=" + isCurrentGeneration(generation));
        if (!isCurrentGeneration(generation)) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation + " result=stale_generation_skipped");
            return;
        }

        List<MainEntitySpec> specs;
        try {
            specs = createMainEntitySpecs(shop, generation.displayType);
        } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
                + " result=specs_preparation_exception " + exception.getMessage());
            generation.complete = true;
            generation.failed = true;
            return;
        }

        generation.expectedEntityCount = specs.size();
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
            + " specsPrepared=" + specs.size() + " expectedEntityCount=" + generation.expectedEntityCount);
        if (specs.isEmpty()) {
            generation.complete = true;
            revealSharedGeneration(generation);
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation + " result=empty_specs_revealed");
            return;
        }

        AtomicInteger remaining = new AtomicInteger(specs.size());
        for (MainEntitySpec spec : specs) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
                + " spec kind=" + spec.kind + " location=" + spec.location + " world=" + (spec.location == null ? "null" : spec.location.getWorld()));
            if (!isCurrentGeneration(generation)) {
                removeEntities(generation.entities);
                return;
            }

            Location entityLocation = spec.location.clone();
            boolean scheduled = executeAtLocation(entityLocation, () -> {
                try {
                    if (!isCurrentGeneration(generation)) {
                        return;
                    }

                    Entity entity = spawnMainEntity(spec);
                    ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
                        + " spawnMainEntity kind=" + spec.kind + " result=" + (entity == null ? "null" : entity.getType() + "#" + entity.getEntityId()));
                    if (entity != null) {
                        generation.entities.add(entity);
                    }
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        generation.complete = true;
                        revealSharedGeneration(generation);
                    }
                }
            });
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] buildSharedGeneration shop=" + shopSignLocation
                + " spec kind=" + spec.kind + " executeAtLocation_scheduled=" + scheduled);
            if (!scheduled) {
                if (remaining.decrementAndGet() == 0) {
                    generation.complete = true;
                    revealSharedGeneration(generation);
                }
            }
        }
    }

    private boolean isCurrentGeneration(SharedGeneration generation) {
        return sharedGeneration == generation;
    }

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

    private Entity spawnMainEntity(MainEntitySpec spec) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawnMainEntity shop=" + shopSignLocation
            + " kind=" + spec.kind + " location=" + spec.location);
        if (spec.location == null || spec.location.getWorld() == null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawnMainEntity shop=" + shopSignLocation + " result=null_location_or_world");
            return null;
        }

        try {
            Entity entity = switch (spec.kind) {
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
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] spawnMainEntity shop=" + shopSignLocation
                + " kind=" + spec.kind + " result=spawned entity=" + (entity == null ? "null" : entity.getType() + "#" + entity.getEntityId()));
            return entity;
        } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] spawnMainEntity shop=" + shopSignLocation
                + " kind=" + spec.kind + " result=spawn_exception " + exception.getMessage());
            return null;
        }
    }

    private void configureItem(Item item, ItemStack itemStack) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] configureItem shop=" + shopSignLocation
            + " unlimitedLifetime=true willAge=false pickupDelay=MAX canPlayerPickup=false canMobPickup=false velocity=zero");
        item.setItemStack(itemStack);
        item.setUnlimitedLifetime(true);
        item.setWillAge(false);
        item.setPickupDelay(Integer.MAX_VALUE);
        item.setCanPlayerPickup(false);
        item.setCanMobPickup(false);
        item.setVelocity(new Vector());
        configureBaseEntity(item);
    }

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

    private void configureBaseEntity(Entity entity) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] configureBaseEntity shop=" + shopSignLocation
            + " entity=" + entity.getType() + "#" + entity.getEntityId()
            + " gravity=false persistent=false invulnerable=true visibleByDefault=false silent=true paperMarker=true");
        entity.setGravity(false);
        entity.setPersistent(false);
        entity.setInvulnerable(true);
        setVisibleByDefault(entity, false);
        entity.setSilent(true);
        PaperDisplayMarker.mark(entity);
    }

    private void revealSharedGeneration(SharedGeneration generation) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] revealSharedGeneration shop=" + shopSignLocation
            + " generation=" + generation.id + " current=" + isCurrentGeneration(generation)
            + " visiblePlayers=" + visiblePlayers.size() + " entityCount=" + generation.entities.size()
            + " this=" + System.identityHashCode(this));
        if (!isCurrentGeneration(generation)) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] revealSharedGeneration shop=" + shopSignLocation + " result=stale_generation_skipped");
            return;
        }

        for (UUID playerId : new HashSet<>(visiblePlayers)) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline() && isSameWorld(player)) {
                // Sync handler's active display tracking for this player/shop
                ShopRevanced.getPlugin().getShopRevancedHandler().addActiveShopDisplay(player, shopSignLocation);
                revealSharedEntity(generation, player);
            } else {
                ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] revealSharedGeneration shop=" + shopSignLocation
                    + " player=" + playerId + " result=player_offline_or_wrong_world");
            }
        }
    }

    private void revealSharedEntity(SharedGeneration generation, Player player) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] revealSharedEntity shop=" + shopSignLocation
            + " player=" + player.getName() + " entityCount=" + generation.entities.size());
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
                    ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] revealSharedEntity shop=" + shopSignLocation
                        + " player=" + player.getName() + " entity=" + entity.getType() + "#" + entity.getEntityId() + " result=showEntity_called");
                } catch (RuntimeException exception) {
                                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] revealSharedEntity shop=" + shopSignLocation
                        + " player=" + player.getName() + " result=reveal_exception " + exception.getMessage());
                }
            }, null);
        }
    }

    private void removePlayerVisibility(Player player) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removePlayerVisibility player=" + player.getName() + " shop=" + shopSignLocation + " visiblePlayers_before=" + visiblePlayers);
        visiblePlayers.remove(player.getUniqueId());
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removePlayerVisibility player=" + player.getName() + " visiblePlayers_after=" + visiblePlayers);

        // Sync handler's active display tracking
        ShopRevanced.getPlugin().getShopRevancedHandler().removeActiveShopDisplay(player, shopSignLocation);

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

    private void removeSharedEntities() {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removeSharedEntities shop=" + shopSignLocation);
        SharedGeneration generation;
        synchronized (sharedLock) {
            generation = sharedGeneration;
            sharedGeneration = null;
            sharedGenerationCounter++;
        }
        visiblePlayers.clear();

        if (generation != null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removeSharedEntities shop=" + shopSignLocation
                + " generation=" + generation.id + " entityCount=" + generation.entities.size());
            removeEntities(generation.entities);
        }
    }

    private void removeEntities(Set<Entity> entities) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removeEntities shop=" + shopSignLocation + " entityCount=" + entities.size());
        for (Entity entity : new HashSet<>(entities)) {
            executeOnEntity(entity, () -> {
                try {
                    ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] removeEntity shop=" + shopSignLocation
                        + " entity=" + entity.getType() + "#" + entity.getEntityId());
                    entity.remove();
                } catch (RuntimeException exception) {
                                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] removeEntity shop=" + shopSignLocation
                        + " entity=" + entity.getType() + "#" + entity.getEntityId() + " result=remove_exception " + exception.getMessage());
                }
            }, null);
        }
    }

    // Display tags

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

    private boolean scheduleTagEntity(Player player, String text, Location location, TagRequest request) {
        if (!isCurrentTagRequest(player, request)) {
            return false;
        }

        return executeAtLocation(location, () -> {
            try {
                createTagEntityAtLocation(player, text, location, request);
            } finally {
                request.completedCount.incrementAndGet();
                request.completeIfFinished();
            }
        });
    }

    private void createTagEntityAtLocation(Player player, String text, Location location,
                                           long globalEpoch, long playerEpoch) {
        createTagEntityAtLocationInternal(player, text, location, globalEpoch, playerEpoch, null, false);
    }

    private void createTagEntityAtLocation(Player player, String text, Location location, TagRequest request) {
        createTagEntityAtLocationInternal(
                player, text, location, request.globalEpoch, request.playerEpoch, request, true);
    }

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

    private boolean isCurrentTagRequest(Player player, long globalEpoch, long playerEpoch) {
        synchronized (tagLock) {
            return isCurrentTagRequestLocked(player, globalEpoch, playerEpoch);
        }
    }

    private boolean isCurrentTagRequest(Player player, TagRequest request) {
        synchronized (tagLock) {
            return isCurrentTagRequestLocked(player, request);
        }
    }

    private boolean isCurrentTagRequest(Player player, TagRequest request, boolean trackedRequest) {
        synchronized (tagLock) {
            return trackedRequest
                    ? isCurrentTagRequestLocked(player, request)
                    : isCurrentTagRequestLocked(player, request.globalEpoch, request.playerEpoch);
        }
    }

    private boolean isCurrentTagRequestLocked(Player player, long globalEpoch, long playerEpoch) {
        return globalEpoch == this.globalTagEpoch
                && playerEpoch == playerTagEpochs.getOrDefault(player.getUniqueId(), 0L);
    }

    private boolean isCurrentTagRequestLocked(Player player, TagRequest request) {
        return pendingTagRequests.get(player.getUniqueId()) == request
                && isCurrentTagRequestLocked(player, request.globalEpoch, request.playerEpoch);
    }

    protected boolean displayTagsVisible(Player player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUniqueId();
        Set<Entity> entities = tagEntities.get(playerId);
        return (entities != null && !entities.isEmpty()) || pendingTagRequests.containsKey(playerId);
    }

    public void addRemoveDisplayTask(Player player) {
        removeDisplayTagsDelayedTask(player);
    }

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

    public DisplayType getType() {
        DisplayType resolved = type;
        if (resolved == null) {
            resolved = ShopRevanced.getPlugin().getDisplayType();
        }
        return resolved;
    }

    public AbstractShop getShop() {
        return ShopRevanced.getPlugin().getShopRevancedHandler().getShop(this.shopSignLocation);
    }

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

    public void cycleType(Player player) {
        AbstractShop shop = getShop();
        if (shop == null || shop.getChestLocation() == null) {
            return;
        }

        Location chestLocation = shop.getChestLocation().clone();
        executeAtLocation(chestLocation, () -> cycleTypeAtLocation(player, shop));
    }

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

    public Vector getShiftOffset(boolean isLeftShift, boolean isRightShift) {
        AbstractShop shop = getShop();
        return shop == null ? new Vector() : getShiftOffset(shop, isLeftShift, isRightShift);
    }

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
         * Computes the spec spawn location for a given display type.
         * This is used for blocking checks to determine if the spawn position is obstructed.
         *
         * @param shop the shop
         * @param displayType the display type
         * @return the spec location, or null if not computable
         */
        public static Location getSpecLocation(AbstractShop shop, DisplayType displayType) {
            if (shop == null || shop.getChestLocation() == null) {
                return null;
            }
            Location chestLocation = shop.getChestLocation();
            Material blockType = chestLocation.getBlock().getType();
            boolean isChest = blockType == Material.CHEST || blockType == Material.TRAPPED_CHEST;

            switch (displayType) {
                case ITEM -> {
                    // ITEM display spawns at chest top (y+0.9 for chest, y+0.98 for other containers)
                    double dropY = isChest ? 0.9 : 0.98;
                    return chestLocation.clone().add(0.5, dropY, 0.5);
                }
                case LARGE_ITEM, GLASS_CASE -> {
                    // These spawn at chest top + 1 block
                    return chestLocation.clone().add(0, 1, 0);
                }
                case ITEM_FRAME -> {
                    // ITEM_FRAME spawns at block above chest, or to the side if blocked
                                    if (!shop.getChestLocation().getWorld().isChunkLoaded(shop.getChestLocation().getChunk())) {
                        return chestLocation.clone().add(0, 1, 0);
                    }
                    Block aboveShop = chestLocation.getBlock().getRelative(BlockFace.UP);
                    if (UtilMethods.materialIsNonIntrusive(aboveShop.getType())) {
                        return aboveShop.getLocation();
                    }
                    // If blocked, try to the side based on facing
                    if (shop.getFacing() != null) {
                        return aboveShop.getRelative(shop.getFacing()).getLocation();
                    }
                    return aboveShop.getLocation();
                }
                default -> {
                    return null;
                }
            }
        }

            /**
             * Computes the location to check for blocking (the block that would visually obstruct the display).
             * For ITEM displays, this is the block above the chest (since the item floats at y+0.9 inside the chest block).
             * For LARGE_ITEM/GLASS_CASE/ITEM_FRAME, this is the spec location itself (they spawn at block positions).
             *
             * @param shop the shop
             * @param displayType the display type
             * @return the location to check for blocking, or null if not computable
             */
            public static Location getBlockingCheckLocation(AbstractShop shop, DisplayType displayType) {
                Location specLocation = getSpecLocation(shop, displayType);
                if (specLocation == null) {
                    return null;
                }
                // For ITEM displays, the spec location is inside the chest block (y+0.9).
                // The blocking check should be the block above the chest (y+1).
                if (displayType == DisplayType.ITEM) {
                    Location chestLocation = shop.getChestLocation();
                    return chestLocation.clone().add(0, 1, 0);
                }
                // For other types, the spec location is at a block position, so check that block.
                return specLocation;
            }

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

    private boolean executeAtLocation(Location location, Runnable task) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] executeAtLocation shop=" + shopSignLocation
            + " location=" + location + " regionScheduler=" + (location.getWorld() == null ? "null_world" : "present"));
        if (location == null || location.getWorld() == null) {
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] executeAtLocation shop=" + shopSignLocation + " result=null_location_or_world");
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
            ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] executeAtLocation shop=" + shopSignLocation + " result=scheduled");
            return true;
        } catch (RuntimeException exception) {
                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] executeAtLocation shop=" + shopSignLocation + " result=schedule_exception " + exception.getMessage());
            return false;
        }
    }

    private void executeOnEntity(Entity entity, Runnable task, Runnable retiredTask) {
        ShopRevanced.getPlugin().getLogger().debug("[ShopDisplayDebug] executeOnEntity shop=" + shopSignLocation
            + " entity=" + (entity == null ? "null" : entity.getType() + "#" + entity.getEntityId()));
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
                    ShopRevanced.getPlugin().getLogger().warning("[ShopDisplayDebug] executeOnEntity shop=" + shopSignLocation
                + " entity=" + entity.getType() + "#" + entity.getEntityId() + " result=schedule_exception " + exception.getMessage());
        }
    }

    private static final class SharedGeneration {
        private final long id;
        private final DisplayType displayType;
        private final Set<Entity> entities = ConcurrentHashMap.newKeySet();
        private volatile boolean complete;
        private volatile boolean failed;
        private volatile int expectedEntityCount;

        private SharedGeneration(long id, DisplayType displayType) {
            this.id = id;
            this.displayType = displayType;
        }
    }

    private enum MainEntityKind {
        ITEM,
        ARMOR_STAND,
        ITEM_FRAME,
        GLOW_ITEM_FRAME
    }

    private static final class MainEntitySpec {
        private final MainEntityKind kind;
        private final Location location;
        private final ItemStack itemStack;
        private final ArmorStandData armorStandData;
        private final BlockFace facing;

        private MainEntitySpec(MainEntityKind kind, Location location, ItemStack itemStack,
                              ArmorStandData armorStandData, BlockFace facing) {
            this.kind = kind;
            this.location = location;
            this.itemStack = itemStack;
            this.armorStandData = armorStandData;
            this.facing = facing;
        }

        private static MainEntitySpec item(Location location, ItemStack itemStack) {
            return new MainEntitySpec(MainEntityKind.ITEM, location, itemStack, null, null);
        }

        private static MainEntitySpec armorStand(ArmorStandData armorStandData) {
            return new MainEntitySpec(MainEntityKind.ARMOR_STAND, armorStandData.getLocation(), null,
                    armorStandData, null);
        }

        private static MainEntitySpec itemFrame(Location location, ItemStack itemStack, BlockFace facing,
                                                boolean glowing) {
            return new MainEntitySpec(glowing ? MainEntityKind.GLOW_ITEM_FRAME : MainEntityKind.ITEM_FRAME,
                    location, itemStack, null, facing);
        }
    }

    private record TagData(String text, Location location) {
    }

    private final class TagRequest {
        private final UUID playerId;
        private final long globalEpoch;
        private final long playerEpoch;
        private final AtomicInteger completedCount = new AtomicInteger();
        private volatile int expectedCount;

        private TagRequest(UUID playerId, long globalEpoch, long playerEpoch) {
            this.playerId = playerId;
            this.globalEpoch = globalEpoch;
            this.playerEpoch = playerEpoch;
        }

        private void completeIfFinished() {
            if (expectedCount > 0 && completedCount.get() >= expectedCount) {
                pendingTagRequests.remove(playerId, this);
            }
        }

        private void cancel() {
            expectedCount = 0;
            pendingTagRequests.remove(playerId, this);
        }
    }
}








