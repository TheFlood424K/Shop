package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.AbstractDisplay;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.tcoded.folialib.wrapper.task.WrappedTask;

/**
 * Tracks one in-progress shop creation conversation between a player and the plugin: the clicked
 * chest, the traded (and barter) item, shop type, and prices, along with the current
 * {@link ChatCreationStep}. It renders floating instruction text above the chest and finally
 * places the shop sign and registers the shop via {@link #createShop(Player)}.
 */
public class ShopRevancedCreationProcess {

    private ChatCreationStep step;

    private Player player;
    private UUID processUUID;
    private UUID playerUUID;
    private Block clickedChest;
    private BlockFace clickedFace;
    private ItemStack itemStack;
    private ItemStack barterItemStack;
    private ShopType shopType;
    boolean isAdmin;
    private PricePair pricePair;
    private boolean destroyArmed;
    private volatile boolean justInteracted;

    public AbstractDisplay display;
    private PlaceholderContext placeholderContext;

    /**
     * Starts a creation process for the clicked chest: creates the floating instruction display
     * above it and begins at the item selection step.
     *
     * @param player the player creating the shop
     * @param clickedChest the chest block the player clicked
     * @param clickedFace the face of the chest that was clicked, where the sign will be attached
     */
    public ShopRevancedCreationProcess(Player player, Block clickedChest, BlockFace clickedFace){
        this.player = player;
        this.processUUID = UUID.randomUUID();
        this.playerUUID = player.getUniqueId();
        this.clickedChest = clickedChest;
        this.clickedFace = clickedFace;
        this.step = ChatCreationStep.ITEM;

        // Displays instructions on top of the chest
        this.display = ShopRevanced.getPlugin().getShopRevancedHandler().createDisplay(clickedChest.getLocation());
        // Setup placeholder context for ShopRevancedMessage
        this.placeholderContext = new PlaceholderContext();
        this.placeholderContext.setPlayer(player);
        this.placeholderContext.setProcess(this);
    }

    /** Removes the floating instruction display above the chest when the display is still enabled. */
    public void cleanup() {
        if (this.display.isEnabled()) {
            this.display.removeDisplayEntities(player, true);
        }
    }

    /** Returns the chest block the player clicked to start this creation process. */
    public Block getClickedChest() {
        return clickedChest;
    }

    /** Returns the clicked chest face, which determines where the shop sign is attached. */
    public BlockFace getClickedFace() {
        return clickedFace;
    }

    /** Returns the shop type chosen for this creation, or {@code null} before the player picks one. */
    public ShopType getShopType() {
        return shopType;
    }

    /**
     * Records the chosen shop type and advances to the price step for gamble shops (which have no
     * amount step), otherwise to the item amount step.
     *
     * @param shopType the shop type the player selected
     */
    public void setShopType(ShopType shopType) {
        this.shopType = shopType;
        if(shopType == ShopType.GAMBLE)
            this.step = ChatCreationStep.ITEM_PRICE;
        else
            this.step = ChatCreationStep.ITEM_AMOUNT;
    }

    /** Returns whether this process creates an administrator shop, bypassing item requirements. */
    public boolean isAdmin() {
        return isAdmin;
    }

    /**
     * Sets whether the shop is created as an admin shop.
     *
     * @param admin whether to create an admin shop
     */
    public void setAdmin(boolean admin) {
        isAdmin = admin;
    }

    /** Returns the amount of the traded item, or {@code 0} before an item has been selected. */
    public int getItemAmount() {
        if(itemStack == null)
            return 0;
        return itemStack.getAmount();
    }

    /**
     * Applies the traded item amount to the previously selected item and advances to the barter
     * item step for barter shops, otherwise to the price step.
     *
     * @param itemAmount the amount the player entered for the traded item
     */
    public void setItemAmount(int itemAmount) {
        this.itemStack.setAmount(itemAmount);
        if(this.shopType == ShopType.BARTER){
            this.step = ChatCreationStep.BARTER_ITEM;
        }
        else {
            this.step = ChatCreationStep.ITEM_PRICE;
        }
    }

    /** Returns the amount of the barter item, or {@code 0} before a barter item has been selected. */
    public int getBarterItemAmount() {
        if(barterItemStack == null)
            return 0;
        return barterItemStack.getAmount();
    }

    /**
     * Applies the barter item amount to the previously selected barter item and marks the process
     * finished.
     *
     * @param barterItemAmount the amount the player entered for the barter item
     */
    public void setBarterItemAmount(int barterItemAmount){
        this.barterItemStack.setAmount(barterItemAmount);
        this.step = ChatCreationStep.FINISHED;
    }

    /**
     * Returns the price pair for this shop (the main price and, for combo shops, the second combo
     * price), lazily initialized to {@code (0, 0)}.
     */
    public PricePair getPricePair(){
        if(pricePair == null)
            this.pricePair = new PricePair(0, 0);
        return pricePair;
    }

    /** Returns the current step of the creation flow. */
    public ChatCreationStep getStep() { return step; }
    public void setStep(ChatCreationStep step) { this.step = step; }

    /** Returns whether cancel-by-breaking is armed: the first deliberate break of the uninitialized chest arms it, and the next break cancels creation. */
    public boolean isDestroyArmed() { return destroyArmed; }
    public void setDestroyArmed(boolean destroyArmed) { this.destroyArmed = destroyArmed; }

    /**
     * True while the player is selecting an item to trade. Hitting the chest during these steps is
     * part of the natural creation flow, not an attempt to destroy the chest, so it must never arm
     * the cancel.
     */
    public boolean isAwaitingItemSelection() {
        return step == ChatCreationStep.ITEM || step == ChatCreationStep.BARTER_ITEM;
    }

    /**
     * Marks that the player just clicked the chest to start or advance creation. In creative mode
     * a single click both interacts and instantly breaks the block, so the coincident
     * BlockBreakEvent (same tick) must not be treated as a destroy attempt. The flag clears on the
     * next tick, leaving later breaks to act normally.
     */
    public void markInteracted() {
        this.justInteracted = true;
        ShopRevanced.getPlugin().getFoliaLib().getScheduler().runLater(() -> this.justInteracted = false, 1L);
    }

    /** Returns whether the player interacted with the chest within the last tick; see {@link #markInteracted()}. */
    public boolean wasJustInteracted() { return justInteracted; }

    /** True for sign-based creation, where a real (uninitialized) ShopRevanced and sign already exist on the chest. */
    public boolean isSignCreation() {
        return step == ChatCreationStep.SIGN_CREATION
                || step == ChatCreationStep.SIGN_ITEM
                || step == ChatCreationStep.SIGN_BARTER_ITEM;
    }

    /**
     * Records the parsed price pair and advances to the combo price step for combo shops,
     * otherwise marks the process finished.
     *
     * @param pricePair the price pair parsed from the player's chat input
     */
    public void setPricePair(PricePair pricePair){
        this.pricePair = pricePair;
        if(this.shopType == ShopType.COMBO)
            this.step = ChatCreationStep.ITEM_PRICE_COMBO;
        else
            this.step = ChatCreationStep.FINISHED;
    }

    /**
     * Finishes creation: places an oak wall sign on the clicked chest face (oriented outward) and
     * creates and initializes the shop, all scheduled at the chest location so it runs in the
     * owning region on Folia. On success the player is notified and the action is logged.
     *
     * @param player the creating player, used for messages and shop initialization
     */
    public void createShop(Player player){
        final ShopRevancedCreationProcess process = this;
        // Run task at the chest block location to ensure it runs in the correct region in Folia
        ShopRevanced.getPlugin().getFoliaLib().getScheduler().runAtLocation(clickedChest.getLocation(), task -> {
            //TODO do some calculation here if clickedFace is filled with a block or UP / DOWN was clicked
            Block signBlock = clickedChest.getRelative(clickedFace);
            signBlock.setType(Material.OAK_WALL_SIGN);

            if(signBlock.getBlockData() instanceof WallSign) {
                Directional wallSignData = (Directional) signBlock.getBlockData();
                wallSignData.setFacing(clickedFace);
                signBlock.setBlockData(wallSignData);
            }

            AbstractShop shop = ShopRevanced.getPlugin().getShopRevancedCreationUtil().createShop(Bukkit.getPlayer(playerUUID), clickedChest, signBlock, getPricePair(), getItemAmount(), isAdmin, shopType, clickedFace, true);
            if(shop == null) {
                return;
            }

            boolean initializedShop = ShopRevanced.getPlugin().getShopRevancedCreationUtil().initializeShop(shop, player, itemStack, barterItemStack);

            if(initializedShop) {
                ShopRevanced.getPlugin().getShopRevancedCreationUtil().sendCreationSuccess(player, shop);
                ShopRevanced.getPlugin().getLogHandler().logAction(player, shop, ShopActionType.INIT);
            }
        });
    }

    /** Returns the unique ID identifying this creation process. */
    public UUID getUniqueID(){
        return processUUID;
    }

    /** Returns the UUID of the player creating the shop, stable even if they disconnect mid-process. */
    public UUID getPlayerUUID(){
        return playerUUID;
    }

    /** Returns the selected traded item, or {@code null} before the player has chosen one. */
    public ItemStack getItemStack() {
        return itemStack;
    }

    /** Returns the selected barter item, or {@code null} for non-barter shops before selection. */
    public ItemStack getBarterItemStack() {
        return barterItemStack;
    }

    /**
     * Stores a defensive clone of the selected traded item and advances to the shop type step.
     *
     * @param itemStack the item the player selected to trade
     */
    public void setItemStack(ItemStack itemStack) {
        this.itemStack = itemStack.clone();
        this.step = ChatCreationStep.SHOP_TYPE;
    }

    /**
     * Stores a defensive clone of the selected barter item, normalized to one unit, and advances
     * to the barter item amount step.
     *
     * @param barterItemStack the item the player selected to barter for
     */
    public void setBarterItemStack(ItemStack barterItemStack) {
        this.barterItemStack = barterItemStack.clone();
        this.barterItemStack.setAmount(1);
        this.step = ChatCreationStep.BARTER_ITEM_AMOUNT;
    }

    /**
     * Sets the shop's main price, creating the price pair if needed, and advances to the combo
     * price step for combo shops, otherwise marks the process finished.
     *
     * @param price the price the player entered for the traded item
     */
    public void setPrice(double price){
        if(pricePair == null)
            pricePair = new PricePair(price, 0);
        pricePair.setPrice(price);
        if(this.shopType == ShopType.COMBO)
            this.step = ChatCreationStep.ITEM_PRICE_COMBO;
        else
            this.step = ChatCreationStep.FINISHED;
    }

    /**
     * Sets the combo shop's second price, creating the price pair if needed, and marks the process
     * finished.
     *
     * @param priceCombo the combo price the player entered
     */
    public void setPriceCombo(double priceCombo){
        if(pricePair == null)
            pricePair = new PricePair(0, priceCombo);
        pricePair.setPriceCombo(priceCombo);
        this.step = ChatCreationStep.FINISHED;
    }

    /**
     * Shows a configured creation message as floating text stacked above the chest, falling back to
     * a normal chat message when the floating creation text feature or the display is disabled.
     *
     * @param key the message key in the messages file
     * @param subkey the sub key of the message to show
     */
    public void displayFloatingText(String key, String subkey) {
        // Check if feature is enabled or not.
        if (!ShopRevanced.getPlugin().getConfig().getBoolean("displayFloatingCreateText") || !this.display.isEnabled()) {
            ShopRevancedMessage.sendMessage(key, subkey, this, player);
            return;
        }
        // Build the lines
        String unformatted = ShopRevancedMessage.getUnformattedMessage(key, subkey);
        String formatted = LegacyComponentSerializer.legacy('§').serialize(ShopRevancedMessage.format(unformatted, this.placeholderContext));
        List<String> lines = UtilMethods.splitStringIntoLines(formatted, ShopRevancedMessage.getTargetMaxLength());
        // Display the lines
        displayFloatingLines(lines);
    }

    /**
     * Shows a list-valued creation message as floating text above the chest, falling back to
     * individual chat messages when the floating creation text feature or the display is disabled.
     *
     * @param key the message key in the messages file
     * @param subkey the sub key of the message list to show
     */
    public void displayFloatingTextList(String key, String subkey) {
        // Check if feature is enabled or not.
        if (!ShopRevanced.getPlugin().getConfig().getBoolean("displayFloatingCreateText") || !this.display.isEnabled()) {
            for (String message : ShopRevancedMessage.getUnformattedMessageList(key, subkey)) {
                if (message != null && !message.isEmpty())
                    ShopRevancedMessage.sendMessage(message, player);
            }
            return;
        }
        List<String> lines = new ArrayList<>();
        // Build the lines
        for (String unformatted : ShopRevancedMessage.getUnformattedMessageList(key, subkey)) {
            if (unformatted != null && !unformatted.isEmpty()){
                String formatted = LegacyComponentSerializer.legacy('§').serialize(ShopRevancedMessage.format(unformatted, this.placeholderContext));
                lines.addAll(UtilMethods.splitStringIntoLines(formatted, ShopRevancedMessage.getTargetMaxLength()));
            }
        }
        // Display the lines
        displayFloatingLines(lines);
    }

    /**
     * Renders the given pre-formatted lines as stacked tag entities above the chest, replacing any
     * text already shown; logs a warning and does nothing when the display is disabled.
     *
     * @param lines the already-formatted lines to display, top line first
     */
    public void displayFloatingLines(List<String> lines) {
        if (!this.display.isEnabled()) {
            ShopRevanced.getPlugin().getLogger().warning("Unable to display floating text for player " + player.getName() + ", Display is disabled");
            return;
        }
        // Remove any existing text
        this.display.removeDisplayEntities(player, true);

        Location loc = this.clickedChest.getLocation().clone().add(0.5,0.625 + (0.248*lines.size()),0.5);
        int i = 0;
        for (String line : lines) {
            this.display.createTagEntity(player, line, loc.clone().add(0, (i * -0.248), 0));
            i++;
        }
    }

    /** Stages of an interactive shop creation, shared by the sign-based and chat-based flows. */
    public enum ChatCreationStep {
        // Sign creation steps
        SIGN_CREATION,
        SIGN_ITEM,
        SIGN_BARTER_ITEM,

        // Chat creation steps
        ITEM,

        SHOP_TYPE,

        ITEM_AMOUNT,

        ITEM_PRICE,

        ITEM_PRICE_COMBO,

        BARTER_ITEM,

        BARTER_ITEM_AMOUNT,

        FINISHED
    }


}






