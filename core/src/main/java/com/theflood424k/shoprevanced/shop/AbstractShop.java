package com.theflood424k.shoprevanced.shop;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.AbstractDisplay;
import com.theflood424k.shoprevanced.handler.ShopRevancedGuiHandler;
import com.theflood424k.shoprevanced.util.*;
import org.bukkit.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.Sound;
import org.bukkit.Effect;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.*;


/**
 * Abstract base class for all ShopRevanced types.
 */
public abstract class AbstractShop {

    protected UUID id = UUID.randomUUID();
    protected boolean needsSave = false;
    protected boolean isLoaded = false;
    protected Location signLocation;
    protected Location chestLocation;
    protected BlockFace facing;
    protected UUID owner;
    protected ItemStack item;
    protected ItemStack secondaryItem;
    // Owners of stripped head profiles (see SkullConfigSanitizer); profiles are re-attached lazily on read.
    protected volatile UUID pendingHeadOwner;
    protected volatile UUID pendingBarterHeadOwner;
    protected AbstractDisplay display;
    protected double price;
    protected int amount;
    protected boolean autoPricingEnabled = false;
    protected boolean isAdmin;
    protected ShopType type;
    protected String[] signLines;
    protected boolean signLinesRequireRefresh;
    protected boolean isPerformingTransaction;
    protected ItemStack guiIcon;
    protected boolean fakeSign;

    protected int stock;
    protected Material cachedContainerType;

    public AbstractShop(Location signLoc, UUID player, double pri, int amt, Boolean admin, BlockFace facing) {
        this.signLocation = signLoc;
        this.owner = player;
        this.price = pri;
        this.amount = amt;
        this.isAdmin = admin;
        this.item = null;
        this.facing = facing;

        this.signLinesRequireRefresh = true; // Reload signs on load in case config changed!

        display = ShopRevanced.getPlugin().getShopRevancedHandler().createDisplay(this.signLocation);
        fakeSign = false;

        if(isAdmin)
            owner = ShopRevanced.getPlugin().getShopRevancedHandler().getAdminUUID();
    }

    /**
     * Creates a new ShopRevanced instance based on the ShopRevanced type.
     *
     * @param signLoc The location of the ShopRevanced sign
     * @param player The player UUID
     * @param pri The price
     * @param priCombo The combo price
     * @param amt The amount
     * @param admin Whether this is an admin ShopRevanced
     * @param shopType The ShopRevanced type
     * @param facing The facing direction
     * @return a new ShopRevanced instance, or null if type is invalid
     */
    public static AbstractShop create(Location signLoc, UUID player, double pri, double priCombo, int amt, Boolean admin, ShopType shopType, BlockFace facing) {

        switch(shopType){
            case SELL:
                return new SellShop(signLoc, player, pri, amt, admin, facing);
            case BUY:
                return new BuyShop(signLoc, player, pri, amt, admin, facing);
            case BARTER:
                return new BarterShop(signLoc, player, pri, amt, admin, facing);
            case GAMBLE:
                return new GambleShop(signLoc, player, pri, amt, admin, facing);
            case COMBO:
                return new ComboShop(signLoc, player, pri, priCombo, amt, admin, facing);
        }
        return null;
    }

    /**
     * Sets the ShopRevanced ID.
     *
     * @param newId The new UUID
     */
    public void setId(UUID newId) {
        this.id = newId;
    }

    /**
     * Gets the ShopRevanced ID.
     *
     * @return the ShopRevanced UUID
     */
    public UUID getId() {
        return id;
    }

    /**
     * Checks if the chunk containing the ShopRevanced is loaded.
     *
     * @return true if the chunk is loaded
     */
    public boolean isChunkLoaded() {
        return UtilMethods.isChunkLoaded(this.getSignLocation());
    }

    //this calls BlockData which loads the chunk the ShopRevanced is in by doing so
    /**
     * Loads this ShopRevanced from its sign and chest locations.
     * <p>
     * Validates the sign and chest blocks, extracts facing direction,
     * and initializes the ShopRevanced's container type.
     * </p>
     *
     * @return true if loaded successfully, false otherwise
     */
    public boolean load() {
        try {
            Block signBlock = signLocation.getBlock();
            if (signBlock.getType() == Material.AIR) {
                ShopRevanced.getPlugin().getLogger().warning("Error attempting to load ShopRevanced! No sign found for ShopRevanced (detected: AIR), deleting ShopRevanced: " + this);
                this.delete();
                return false;
            }
            if (!(signBlock.getBlockData() instanceof WallSign)) {
                ShopRevanced.getPlugin().getLogger().warning("Error attempting to load ShopRevanced! Sign Block for ShopRevanced is not a WallSign (detected: " + signBlock.getType() + "), deleting ShopRevanced: " + this);
                this.delete();
                return false;
            }
            facing = ((WallSign) signBlock.getBlockData()).getFacing();
            Block chestBlock = signBlock.getRelative(facing.getOppositeFace());
            chestLocation = chestBlock.getLocation();

            if (!ShopRevanced.getPlugin().getShopRevancedHandler().isChest(chestBlock)){
                ShopRevanced.getPlugin().getLogger().warning("Error attempting to load ShopRevanced! Invalid block type detected when trying to load ShopRevanced Chest (detected: " + chestBlock.getType() + "), deleting ShopRevanced: " + this);
                this.delete();
                return false;
            }
            // Now that we are loaded, we can update the stock
            // Force sign lines to refresh on load. This avoids stale sign text when the cached stock
            // matches the newly calculated stock (updateStock() only forces sign updates on change).
            this.signLinesRequireRefresh = true;
            this.updateStock();
            // Prime the container type on the owning region thread so off-thread readers
            // (e.g. the metrics task) can use the cached value without touching the block.
            this.getContainerType();
            ShopRevanced.getPlugin().getLogger().debug("Loaded ShopRevanced successfully: " + this);
            isLoaded = true;
            return true;
        } catch (Error | Exception error) {
            //this ShopRevanced has no sign on it. return false
            ShopRevanced.getPlugin().getLogger().warning("Unknown error while attempting to load ShopRevanced sign and/or chest! Deleting ShopRevanced: " + this);
            this.delete();
            return false;
        }
    }

    /**
     * Checks if the ShopRevanced needs to be saved.
     *
     * @return true if the ShopRevanced needs saving
     */
    public boolean needsSave() {
        return needsSave;
    }

    /**
     * Sets whether the ShopRevanced needs to be saved.
     *
     * @param shouldSave true if the ShopRevanced should be saved
     */
    public void setNeedsSave(boolean shouldSave) {
        needsSave = shouldSave;
    }

    //abstract methods that must be implemented in each ShopRevanced subclass

    /**
     * Calculates the current stock level for this ShopRevanced.
     * <p>
     * For admin shops returns Integer.MAX_VALUE. Otherwise determines how
     * many items are available divided by the amount per transaction.
     * </p>
     *
     * @return the calculated stock level
     */
    protected int calculateStock() {
        if(this.isAdmin) {
            // There is always stock in the admin ShopRevanced!
            stock = Integer.MAX_VALUE;
            return stock;
        }
        if(this.getInventory() == null || this.getItemStack() == null) {
            //if stock is already calculated but now inventory is null, use old stock value
            if(stock != -1)
                return stock;
            else
                stock = -1;
            return stock;
        }
        int itemsInShop = InventoryUtils.getAmount(this.getInventory(), this.getItemStack());
        stock = itemsInShop / this.getAmount();
        if(stock == 0 && ShopRevanced.getPlugin().getAllowPartialSales()){
            // Calculate the minimum items required to show as in stock
            int minItemAmountRequired = (int) Math.ceil(1 / this.getPricePerItem());

            if(itemsInShop >= minItemAmountRequired){
                stock = 1;
            }
        }
        return stock;
    }

    /**
     * Updates the stock level for this ShopRevanced.
     * <p>
     * Recalculates stock and updates the sign if it has changed.
     * Also updates Bluemap markers if applicable.
     * </p>
     */
    public void updateStock() {
        int oldStock = stock;

        // Update the stock
        this.calculateStock();

        // Update sign if needed
        boolean hasStockChange = stock != oldStock;
        if(hasStockChange){
            ShopRevanced.getPlugin().getLogger().trace("[AbstractShop.updateStock] updateSign, new stock != oldStock! newStock: " + stock + " old stock: " + oldStock + "\n" + this);
            this.updateSign(true);

            //also set marker in here if using a marker integration
            if(ShopRevanced.getPlugin().getBluemapHookListener() != null) {
                ShopRevanced.getPlugin().getBluemapHookListener().updateMarker(this);
            }

            needsSave = true;
            return;
        }

        // Allow sign to update if there is a pending change (signLinesRequireRefresh)
        this.updateSign();
    }

    /**
     * Gets the current stock level for this ShopRevanced.
     *
     * @return the current stock level (Integer.MAX_VALUE for admin shops)
     */
    public int getStock(){
        if(isAdmin){
            return Integer.MAX_VALUE;
        }
        return stock;
    }

    /**
     * Sets the stock level when loading from storage.
     *
     * @param stock the stock level to set
     */
    public void setStockOnLoad(int stock){
        this.stock = stock;
    }

    /**
     * Checks if this ShopRevanced has been initialized with an item.
     *
     * @return true if the ShopRevanced has an item set
     */
    public boolean isInitialized(){
        return (item != null);
    }

    //getter methods

    /**
     * Gets the sign location.
     *
     * @return the sign location
     */
    public Location getSignLocation() {
        return signLocation;
    }

    /**
     * Gets the wall sign block data.
     *
     * @return the wall sign, or null if not loaded or not a wall sign
     */
    public WallSign getSign(){
        if (!this.isChunkLoaded()) { return null; }
        BlockData signBlockData = this.getSignLocation().getBlock().getBlockData();
        if(signBlockData instanceof WallSign){
            return (WallSign)signBlockData;
        }
        return null;
    }

    /**
     * Gets the chest location.
     *
     * @return the chest location
     */
    public Location getChestLocation() {
        return chestLocation;
    }

    /**
     * Gets the inventory for this ShopRevanced's chest.
     *
     * @return the inventory, or null if unavailable
     */
    public Inventory getInventory() {
        if(chestLocation == null || signLocation == null || !this.isChunkLoaded())
            return null;
        Block chestBlock = chestLocation.getBlock();
        if(chestBlock.getState() instanceof InventoryHolder){
            return ((InventoryHolder)(chestBlock.getState())).getInventory();
        }
        return null;
    }

    /**
     * Gets the cached container type.
     *
     * @return the container material, or null if unavailable
     */
    public Material getContainerType() {
        if(cachedContainerType != null)
            return cachedContainerType;
        if(chestLocation == null || !this.isChunkLoaded())
            return null;
        try {
            cachedContainerType = chestLocation.getBlock().getType();
            return cachedContainerType;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Gets the owner UUID.
     *
     * @return the owner UUID
     */
    public UUID getOwnerUUID() {
        return owner;
    }

    /**
     * Gets the owner name.
     *
     * @return "admin" for admin shops, cached player name, or "CLOSED" if unavailable
     */
    public String getOwnerName() {
        if(this.isAdmin())
            return "admin";

        if (this.getOwnerUUID() != null) {
            // Use cache first - this avoids expensive disk I/O
            return PlayerNameCache.getName(this.getOwnerUUID());
        }

// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        return ChatColor.RED + "CLOSED";
    }

    /**
     * Gets the offline player owner.
     *
     * @return the offline player
     */
    public OfflinePlayer getOwner() {
        return Bukkit.getOfflinePlayer(this.owner);
    }

    /**
     * Gets a clone of the item stack with transaction amount set.
     *
     * @return the item stack, or null if not set
     */
    public ItemStack getItemStack() {
        if (item != null) {
            ItemStack is = item.clone();
            is.setAmount(this.getAmount());
            PlayerHeadCache.attachCompleteProfile(is, pendingHeadOwner);
            return is;
        }
        return null;
    }

    /**
     * Gets a clone of the secondary item stack for barter shops.
     *
     * @return the secondary item stack, or null if not set
     */
    public ItemStack getSecondaryItemStack() {
        if (secondaryItem != null) {
            ItemStack is = secondaryItem.clone();
            is.setAmount((int)this.getPrice());
            PlayerHeadCache.attachCompleteProfile(is, pendingBarterHeadOwner);
            return is;
        }
        return null;
    }

    /**
     * Sets the owner of the stripped head profile on the traded item, so a resolved profile can be
     * re-attached lazily when the item is read.
     *
     * @param uuid the profile owner UUID, or null to clear
     */
    public void setPendingHeadOwner(UUID uuid) {
        this.pendingHeadOwner = uuid;
    }

    /**
     * Gets the owner of the stripped head profile on the traded item.
     *
     * @return the profile owner UUID, or null when the item carries no pending head
     */
    public UUID getPendingHeadOwner() {
        return pendingHeadOwner;
    }

    /**
     * Gets the owner of the stripped head profile on the barter item.
     *
     * @return the profile owner UUID, or null when the barter item carries no pending head
     */
    public UUID getPendingBarterHeadOwner() {
        return pendingBarterHeadOwner;
    }

    /**
     * Sets the owner of the stripped head profile on the barter item, so a resolved profile can be
     * re-attached lazily when the item is read.
     *
     * @param uuid the profile owner UUID, or null to clear
     */
    public void setPendingBarterHeadOwner(UUID uuid) {
        this.pendingBarterHeadOwner = uuid;
    }

    /**
     * Gets the display associated with this ShopRevanced.
     *
     * @return the display instance
     */
    public AbstractDisplay getDisplay() {
        return display;
    }

    /**
     * Gets the price for this ShopRevanced.
     *
     * @return the price
     */
    public double getPrice() {
        return price;
    }

    /**
     * Gets the price per individual item.
     *
     * @return the price per item
     */
    public double getPricePerItem() {
        // Calculate pricePerItem for partial sales, round up!
        double pricePer = this.getPrice() / this.getAmount();

        return pricePer;
    }

    /**
     * Gets the number of items per price unit.
     *
     * @return items per price unit
     */
    public double getItemsPerPriceUnit() {
        // Calculate items you can get for each price unit, round down!
        double pricePer = this.getAmount() / this.getPrice();

        return pricePer;
    }

    /**
     * Gets the formatted price string.
     *
     * @return the price string
     */
    public String getPriceString() {
        if(this.type == ShopType.BARTER && this.isInitialized()){
            return (int)this.getPrice() + " " + PlainTextComponentSerializer.plainText().serialize(ShopRevanced.getPlugin().getItemNameUtil().getName(this.getSecondaryItemStack()));
        }
        return ShopRevanced.getPlugin().getPriceString(this.price, false);
    }

    /**
     * Gets the formatted price per item string.
     *
     * @return the price per item string
     */
    public String getPricePerItemString() {
        double pricePer = this.getPricePerItem();
        return ShopRevanced.getPlugin().getPriceString(pricePer, true);
    }

    /**
     * Checks if this is an admin ShopRevanced.
     *
     * @return true if admin ShopRevanced
     */
    public boolean isAdmin() {
        return isAdmin;
    }

    /**
     * Sets whether this is an admin ShopRevanced.
     * <p>
     * Only use this method if the ShopRevanced has not been added to the main handler maps yet.
     * </p>
     *
     * @param isAdmin true if admin ShopRevanced
     */
    public void setAdmin(boolean isAdmin){
        this.isAdmin = isAdmin;
        if(isAdmin)
            this.owner = ShopRevanced.getPlugin().getShopRevancedHandler().getAdminUUID();
    }

    /**
     * Returns whether auto-pricing is enabled for this shop.
     *
     * @return true if auto-pricing is active for this shop
     */
    public boolean isAutoPricingEnabled() {
        return autoPricingEnabled;
    }

    /**
     * Sets whether auto-pricing is enabled for this shop (per-item opt-out).
     *
     * @param enabled true to allow auto-pricing adjustments on this shop
     */
    public void setAutoPricingEnabled(boolean enabled) {
        this.autoPricingEnabled = enabled;
    }

    /**
     * Gets the ShopRevanced type.
     *
     * @return the ShopRevanced type
     */
    public ShopType getType() {
        return type;
    }

    /**
     * Gets the amount of items per transaction.
     *
     * @return the amount per transaction
     */
    public int getAmount() {
        return amount;
    }

    /**
     * Gets the facing direction of the ShopRevanced sign.
     *
     * @return the facing direction
     */
    public BlockFace getFacing(){
        return facing;
    }

    /**
     * Gets the GUI icon for this ShopRevanced.
     *
     * @return the GUI icon
     */
    public ItemStack getGuiIcon(){
        // Load it when it is first called
        if (guiIcon == null) { this.refreshGuiIcon(); }
        ItemStack icon = guiIcon.clone();
        PlayerHeadCache.attachCompleteProfile(icon, pendingHeadOwner);
        return icon;
    }

    //setter methods

    /**
     * Sets the item stack for this ShopRevanced.
     *
     * @param is the item stack to set
     */
    public void setItemStack(ItemStack is) {
        // If the item stack passed is null, go ahead and just skip it.
        if (is == null) return;

        // Remove "0 Damage" from item meta (old config bug)
        ItemStack normalized = this.removeZeroDamageMeta(is.clone());
        UUID pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        this.item = normalized;
        this.pendingHeadOwner = pendingOwner;
        this.calculateStock();
        this.updateSign(true);
    }

    /**
     * Sets the secondary item stack for this ShopRevanced.
     *
     * @param is the secondary item stack to set
     */
    public void setSecondaryItemStack(ItemStack is) {
        ItemStack normalized = this.removeZeroDamageMeta(is.clone());
        UUID pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        this.secondaryItem = normalized;
        this.pendingBarterHeadOwner = pendingOwner;
        this.calculateStock();
        this.updateSign(true);
    }

    /**
     * Removes zero damage metadata from an item stack.
     * <p>
     * Removes legacy durability metadata where damage is 0.
     * </p>
     *
     * @param item the item stack to process
     * @return the processed item stack
     */
    public ItemStack removeZeroDamageMeta(ItemStack item) {
        try {
            // In the past we used to explicitly set the durability of an item to be 0, this caused blocks/items to be saved
            // with extra NBT data that we don't actually want. For example, dirt shouldn't have a damage of 0.
            // Detect if we set it to 0, and if so, remove it from the ItemMeta!
            if (item.getItemMeta() instanceof Damageable && ((Damageable) item.getItemMeta()).getDamage() == 0) {
                String components = item.getItemMeta().getAsComponentString(); // example: "[minecraft:damage=53]"

                // Remove it from the array
                components = components.replace(",minecraft:damage=0", ""); // Middle of an array
                components = components.replace("minecraft:damage=0,", ""); // Start of an array
                components = components.replace("minecraft:damage=0", ""); // Only object in array

                // Convert it back into an item
                String itemTypeKey = item.getType().getKey().toString(); // example: "minecraft:diamond_sword"
                String itemAsString = itemTypeKey + components; // results in: "minecraft:diamond_sword[minecraft:damage=53]"
                return Bukkit.getItemFactory().createItemStack(itemAsString);
            }

            // Default return original item
            return item;
        } catch (Exception e) {
            ShopRevanced.getPlugin().getLogger().debug("Error removing zero damage meta from item: " + item);
            ShopRevanced.getPlugin().getLogger().helpful("checkItemDurability feature may be unsupported on your version of Paper/Spigot!");
            return item;
        } catch (Error e) {
            ShopRevanced.getPlugin().getLogger().debug("Error removing zero damage meta from item: " + item);
            ShopRevanced.getPlugin().getLogger().helpful("checkItemDurability feature may be unsupported on your version of Paper/Spigot!");
            return item;
        }
    }

    /**
     * Sets the owner UUID.
     *
     * @param newOwner the new owner UUID
     */
    public void setOwner(UUID newOwner){
        this.owner = newOwner;
    }

    /**
     * Sets the price.
     * <p>
     * The price change is reflected on the sign and GUI icon via the shop's
     * owning region thread (Folia-safe).
     *
     * @param price the price to set
     */
    public void setPrice(double price){
        this.price = price;
        this.updateSign(true);
    }

    /**
     * Sets the amount per transaction.
     *
     * @param amount the amount to set
     */
    public void setAmount(int amount){
        this.amount = amount;
    }

    /**
     * Refreshes the GUI icon for this ShopRevanced.
     */
    public void refreshGuiIcon() {
        if(this.type != ShopType.GAMBLE) {
            if (this.getItemStack() == null)
                return;
            guiIcon = this.getItemStack().clone();
            guiIcon.setAmount(1);
        }
        else{
            guiIcon = ShopRevanced.getPlugin().getGambleDisplayItem().clone();
            guiIcon.setAmount(1);
        }

        //get the placeholder icon with all of the unformatted fields
        ItemStack placeHolderIcon = ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.ALL_SHOP_ICON, null, null);

        String name = ShopRevancedMessage.formatMessage(placeHolderIcon.getItemMeta().getDisplayName(), this, null, false);
        List<String> lore = new ArrayList<>();
        for(String loreLine : placeHolderIcon.getItemMeta().getLore()){
            // Don't add barter line to non barter shops
            if(loreLine.contains("[barter item]") && this.getType() != ShopType.BARTER) continue;
            // Add all lore lines
            PlaceholderContext context = new PlaceholderContext();
            context.setShop(this);
            lore.add(LegacyComponentSerializer.legacy('§').serialize(ShopRevancedMessage.format(loreLine, context)));
        }

        ItemMeta iconMeta = guiIcon.getItemMeta();
        iconMeta.setDisplayName(name);
        iconMeta.setLore(lore);

        PersistentDataContainer container = iconMeta.getPersistentDataContainer();
        container.set(ShopRevanced.getPlugin().getSignLocationNameSpacedKey(), PersistentDataType.STRING, UtilMethods.getCleanLocation(this.getSignLocation(), true));

        guiIcon.setItemMeta(iconMeta);
    }

    /**
     * Gets the durability percentage of the ShopRevanced item.
     *
     * @return the durability percentage
     */
    public int getItemDurabilityPercent(){
        ItemStack item = this.getItemStack().clone();
        return UtilMethods.getDurabilityPercent(item);
    }

    /**
     * Gets the durability percentage of the secondary ShopRevanced item.
     *
     * @return the durability percentage
     */
    public int getSecondaryItemDurabilityPercent(){
        ItemStack item = this.getSecondaryItemStack().clone();
        return UtilMethods.getDurabilityPercent(item);
    }

    /**
     * Checks if a transaction is currently being performed.
     *
     * @return true if performing a transaction
     */
    public boolean isPerformingTransaction(){
        return isPerformingTransaction;
    }

    /**
     * Sets whether a transaction is currently being performed on this ShopRevanced.
     * Used as a reentrancy guard so overlapping transactions on the same shop are rejected.
     *
     * @param performing true if a transaction is in progress
     */
    public void setPerformingTransaction(boolean performing){
        this.isPerformingTransaction = performing;
    }

    /**
     * Gets the current sign lines.
     *
     * @return the sign lines
     */
    public String[] getSignLines() { return signLines; }
    /**
     * Updates the sign display.
     */
    public void updateSign() { this.updateSign(false); }
    /**
     * Updates the sign display.
     *
     * @param forceUpdate if true forces update
     */
    public void updateSign(boolean forceUpdate) {
        // If we don't need to update the lines, then don't update them!
        if (!signLinesRequireRefresh && !forceUpdate) { return; }
        // Do not trigger the sign update if the chunk has not been loaded yet
        if (!this.isChunkLoaded()) { if (forceUpdate) { signLinesRequireRefresh = true; } return; }
        // Immediately set to false to prevent multiple calls to updateSign overlapping
        signLinesRequireRefresh = false;
        signLines = ShopRevancedMessage.getSignLines(this, this.type);

        // Use the sign's location to ensure the update runs in the correct region in Folia
        ShopRevanced.getPlugin().getFoliaLib().getScheduler().runAtLocationLater(signLocation, task -> {
            // Update the GUI Icon since the sign needs an update.
            refreshGuiIcon();

            Sign signBlock;
            try {
                signBlock = (Sign) signLocation.getBlock().getState(); // this will load the sign
            } catch (ClassCastException e){
                ShopRevanced.getPlugin().getLogger().warning("Error attempting to update ShopRevanced sign! Sign Block for ShopRevanced is not a Sign (detected: " + signLocation.getBlock().getType() + "), deleting ShopRevanced: " + this);
                this.delete();
                return;
            }

            String[] oldLines = signBlock.getLines();
            String[] newLines = signLines.clone();
            boolean hasSignUpdate = false;
            // If the sign lines are the same, don't update them!
            boolean linesMatch = newLines[0].equals(oldLines[0]) && newLines[1].equals(oldLines[1]) && newLines[2].equals(oldLines[2]) && newLines[3].equals(oldLines[3]);

            if (!isInitialized()) {
                hasSignUpdate = true; // force update the sign
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                signBlock.setLine(0, ChatColor.RED + ChatColor.stripColor(newLines[0]));
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                signBlock.setLine(1, ChatColor.RED + ChatColor.stripColor(newLines[1]));
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                signBlock.setLine(2, ChatColor.RED + ChatColor.stripColor(newLines[2]));
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                signBlock.setLine(3, ChatColor.RED + ChatColor.stripColor(newLines[3]));
            } else if (!linesMatch) {
                hasSignUpdate = true; // force update the sign
                signBlock.setLine(0, newLines[0]);
                signBlock.setLine(1, newLines[1]);
                signBlock.setLine(2, newLines[2]);
                signBlock.setLine(3, newLines[3]);
            }
            // If the sign is glowing, update it if the setting has changed
            boolean shouldGlow = ShopRevanced.getPlugin().getGlowingSignText();
            if (shouldGlow != signBlock.isGlowingText()) {
                hasSignUpdate = true;
                signBlock.setGlowingText(shouldGlow);
            }
            // Update the sign if it has changed
            if (hasSignUpdate) { signBlock.update(true); }

            // Update the floating holograms for anybody who currently has them open
            if (display != null) display.updateDisplayTags();
        }, 2);
    }

    /**
     * Deletes this ShopRevanced.
     */
    public void delete() { this.delete(true); }
    /**
     * Deletes this ShopRevanced.
     *
     * @param forceSave if true forces save before deletion
     */
    public void delete(boolean forceSave) {
        try {
            // First, remove the ShopRevanced from the ShopRevanced handler in case of any errors with later methods.
            ShopRevanced.getPlugin().getShopRevancedHandler().removeShop(this, forceSave);

            if(ShopRevanced.getPlugin().getDisplayLightLevel() > 0 && this.getChestLocation() != null) {
                Block chestBlock = this.getChestLocation().getBlock();
                if (chestBlock != null && ShopRevanced.getPlugin().getShopRevancedHandler().isChest(chestBlock)) {
                    Block displayBlock = chestBlock.getRelative(BlockFace.UP);
                    if(UtilMethods.materialIsNonIntrusive(displayBlock.getType())) {
                        displayBlock.setType(Material.AIR);
                    }
                }
            }

            Block b = this.getSignLocation().getBlock();
            if (b.getBlockData() instanceof WallSign) {
                Sign signBlock = (Sign) b.getState();
                String[] deletedLines = ShopRevancedMessage.getSignLines("deleted", this);
                signBlock.setLine(0, deletedLines[0]);
                signBlock.setLine(1, deletedLines[1]);
                signBlock.setLine(2, deletedLines[2]);
                signBlock.setLine(3, deletedLines[3]);
                signBlock.update(true);
            }

            // Finally, remove any active displays
            if (display != null) {
                display.remove(null);
            }
            ShopRevanced.getPlugin().getLogger().debug("Deleted ShopRevanced " + this);
        } catch (Error | Exception e) {
            ShopRevanced.getPlugin().getLogger().severe("Unknown error attempting to delete ShopRevanced, deletion might not have fully completed successfully: " + e.getMessage());
            ShopRevanced.getPlugin().getLogger().debug("Full stack trace for ShopRevanced deletion error: ", e);
        }
    }

    /**
     * Teleports a player to this ShopRevanced.
     *
     * @param player the player to teleport
     */
    public void teleportPlayer(Player player){
        if(player == null)
            return;

        if(chestLocation == null) {
            this.load();
            Location loc = this.getSignLocation().getBlock().getRelative(BlockFace.UP).getLocation().add(0.5, 0, 0.5);
            ShopRevanced.getPlugin().getFoliaLib().getScheduler().teleportAsync(player, loc);
        }
        else {
            Location loc = this.getSignLocation().getBlock().getRelative(facing).getLocation().add(0.5, 0, 0.5);
            loc.setYaw(UtilMethods.faceToYaw(facing.getOppositeFace()));
            loc.setPitch(25.0f);

            ShopRevanced.getPlugin().getFoliaLib().getScheduler().teleportAsync(player, loc);
        }
        ShopRevanced.getPlugin().getShopRevancedListener().addTeleportCooldown(player);
    }

    /**
     * Prints sales information to a player.
     *
     * @param player the player to send information to
     */
    public void printSalesInfo(Player player) {
        for (String message : ShopRevancedMessage.getUnformattedMessageList(this.getType().toString(), "description")) {
            if (message != null && !message.isEmpty()) {
                Map<ItemStack, Integer> items = new HashMap<>();
                items.put(this.item, this.amount);
                if (this.getSecondaryItemStack() != null) { items.put(this.getSecondaryItemStack(), (int) this.price); }
                ShopRevancedMessage.sendMessage(message, player, this);
            }
        }
    }

    /**
     * Checks if this ShopRevanced has a fake sign.
     *
     * @return true if fake sign
     */
    public boolean isFakeSign(){
        return fakeSign;
    }

    /**
     * Sets whether this ShopRevanced has a fake sign.
     *
     * @param fakeSign true if fake sign
     */
    public void setFakeSign(boolean fakeSign){
        this.fakeSign = fakeSign;
    }

    /**
     * Executes a click action for this ShopRevanced.
     *
     * @param event the player interact event
     * @param clickType the click type
     * @return true if action executed
     */
    public boolean executeClickAction(PlayerInteractEvent event, ShopClickType clickType){
        ShopAction action = ShopRevanced.getPlugin().getShopAction(clickType);
        if(action == null)
            return false; //there is no action mapped to this click type
        Player player = event.getPlayer();

        switch(action) {
            case TRANSACT:
                ShopRevanced.getPlugin().getTransactionHelper().executeTransactionFromEvent(event, this, false);
                break;
            case TRANSACT_FULLSTACK:
                ShopRevanced.getPlugin().getTransactionHelper().executeTransactionFromEvent(event, this, true);
                break;
            case VIEW_DETAILS:
                this.printSalesInfo(player);
                break;
            case CYCLE_DISPLAY:
                //player clicked another player's ShopRevanced sign
                if (!this.getOwnerName().equals(player.getName())) {
                    //player has permission to change another player's ShopRevanced display
                    if((!ShopRevanced.getPlugin().usePerms() && player.isOp()) || (ShopRevanced.getPlugin().usePerms() && player.hasPermission("shop.operator"))) {
                        this.getDisplay().cycleType(player);
                    }
                //player clicked own ShopRevanced sign
                } else {
                    if(ShopRevanced.getPlugin().usePerms() && !player.hasPermission("shop.setdisplay"))
                        return false;

                    this.getDisplay().cycleType(player);
                }
                break;
            default:
                break;
        }
        return true;
    }

    /**
     * Sends effects to the player.
     *
     * @param success true if transaction was successful
     * @param player the player
     */
    public void sendEffects(boolean success, Player player){
        try {
            if (success) {
                if (ShopRevanced.getPlugin().playSounds()) player.playSound(this.getSignLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
                if (ShopRevanced.getPlugin().playEffects()) player.getWorld().playEffect(this.getChestLocation(), Effect.DESTROY_BLOCK, Material.EMERALD_BLOCK.createBlockData());
            } else {
                if (ShopRevanced.getPlugin().playSounds()) player.playSound(this.getSignLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0F, 1.0F);
                if (ShopRevanced.getPlugin().playEffects()) player.getWorld().playEffect(this.getChestLocation(), Effect.DESTROY_BLOCK, Material.REDSTONE_BLOCK.createBlockData());
            }
        } catch (Error e) {
            ShopRevanced.getPlugin().getLogger().debug("Error playing ShopRevanced effects: " + e.getMessage());
        } catch (Exception e) {
            ShopRevanced.getPlugin().getLogger().debug("Error playing ShopRevanced effects: " + e.getMessage());
        }
    }

    @Override
    public String toString() {
        String worldName = "unknown";
        try {
            if (signLocation != null && signLocation.getWorld() != null) {
                worldName = signLocation.getWorld().getName();
            }
        } catch (Exception e) {
            // Avoid accessing world asynchronously on Folia
            worldName = "unknown";
        }
        return "AbstractShop{" +
                "type=" + (type != null ? type.toString().toUpperCase() : "null") +
                (isAdmin ? ", isAdmin=" + isAdmin : "") +
                ", owner=" + this.getOwnerName() +
                ", loc=" + ((signLocation != null) ? worldName + ":" + signLocation.getBlockX() + "/" + signLocation.getBlockY() + "/" + signLocation.getBlockZ() : "null") +
                ", price=" + price +
                ", amount=" + amount +
                ", stock=" + stock +
                ", item=" + (item != null ? PlainTextComponentSerializer.plainText().serialize(ShopRevanced.getPlugin().getItemNameUtil().getName(item)) : "null") +
                (secondaryItem != null ? ", secondaryItem=" + PlainTextComponentSerializer.plainText().serialize(ShopRevanced.getPlugin().getItemNameUtil().getName(secondaryItem)) : "") +
                ", id=" + (this.getId() != null ? this.getId().toString().substring(0, Math.min(5, this.getId().toString().length())) : "null") +
                ", filename=" + this.getOwnerUUID() + ".yml" +
                ", needsSave=" + this.needsSave +
                ", isLoaded=" + this.isLoaded +
                '}';
    }
}





