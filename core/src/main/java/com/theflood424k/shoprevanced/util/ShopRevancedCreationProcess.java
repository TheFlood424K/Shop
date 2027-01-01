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

    public void cleanup() {
        if (this.display.isEnabled()) {
            this.display.removeDisplayEntities(player, true);
        }
    }

    public Block getClickedChest() {
        return clickedChest;
    }

    public BlockFace getClickedFace() {
        return clickedFace;
    }

    public ShopType getShopType() {
        return shopType;
    }

    public void setShopType(ShopType shopType) {
        this.shopType = shopType;
        if(shopType == ShopType.GAMBLE)
            this.step = ChatCreationStep.ITEM_PRICE;
        else
            this.step = ChatCreationStep.ITEM_AMOUNT;
    }

    public boolean isAdmin() {
        return isAdmin;
    }

    public void setAdmin(boolean admin) {
        isAdmin = admin;
    }

    public int getItemAmount() {
        if(itemStack == null)
            return 0;
        return itemStack.getAmount();
    }

    public void setItemAmount(int itemAmount) {
        this.itemStack.setAmount(itemAmount);
        if(this.shopType == ShopType.BARTER){
            this.step = ChatCreationStep.BARTER_ITEM;
        }
        else {
            this.step = ChatCreationStep.ITEM_PRICE;
        }
    }

    public int getBarterItemAmount() {
        if(barterItemStack == null)
            return 0;
        return barterItemStack.getAmount();
    }

    public void setBarterItemAmount(int barterItemAmount){
        this.barterItemStack.setAmount(barterItemAmount);
        this.step = ChatCreationStep.FINISHED;
    }

    public PricePair getPricePair(){
        if(pricePair == null)
            this.pricePair = new PricePair(0, 0);
        return pricePair;
    }

    public ChatCreationStep getStep() { return step; }
    public void setStep(ChatCreationStep step) { this.step = step; }

    public boolean isDestroyArmed() { return destroyArmed; }
    public void setDestroyArmed(boolean destroyArmed) { this.destroyArmed = destroyArmed; }

    // True while the player is selecting an item to trade. Hitting the chest during these steps is part of
    // the natural creation flow, not an attempt to destroy the chest, so it must never arm the cancel.
    public boolean isAwaitingItemSelection() {
        return step == ChatCreationStep.ITEM || step == ChatCreationStep.BARTER_ITEM;
    }

    // Marks that the player just clicked the chest to start or advance creation. In creative mode a single
    // click both interacts and instantly breaks the block, so the coincident BlockBreakEvent (same tick) must
    // not be treated as a destroy attempt. The flag clears on the next tick, leaving later breaks to act normally.
    public void markInteracted() {
        this.justInteracted = true;
        ShopRevanced.getPlugin().getFoliaLib().getScheduler().runLater(() -> this.justInteracted = false, 1L);
    }

    public boolean wasJustInteracted() { return justInteracted; }

    // True for sign-based creation, where a real (uninitialized) ShopRevanced and sign already exist on the chest.
    public boolean isSignCreation() {
        return step == ChatCreationStep.SIGN_CREATION
                || step == ChatCreationStep.SIGN_ITEM
                || step == ChatCreationStep.SIGN_BARTER_ITEM;
    }

    public void setPricePair(PricePair pricePair){
        this.pricePair = pricePair;
        if(this.shopType == ShopType.COMBO)
            this.step = ChatCreationStep.ITEM_PRICE_COMBO;
        else
            this.step = ChatCreationStep.FINISHED;
    }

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
                // The creation flow already spawns the new shop's display for the creator
                // (ShopRevancedCreationUtil#initializeShop calls shop.getDisplay().spawn(player)),
                // even for a stationary creator. Do not force-process here: its clean-slate
                // cleanup would wipe the just-created display and the positional re-lookup can
                // miss it (e.g. creator not within search radius), leaving no display at all.
            }
        });
    }

    public UUID getUniqueID(){
        return processUUID;
    }

    public UUID getPlayerUUID(){
        return playerUUID;
    }

    public ItemStack getItemStack() {
        return itemStack;
    }

    public ItemStack getBarterItemStack() {
        return barterItemStack;
    }

    public void setItemStack(ItemStack itemStack) {
        this.itemStack = itemStack.clone();
        this.step = ChatCreationStep.SHOP_TYPE;
    }

    public void setBarterItemStack(ItemStack barterItemStack) {
        this.barterItemStack = barterItemStack.clone();
        this.barterItemStack.setAmount(1);
        this.step = ChatCreationStep.BARTER_ITEM_AMOUNT;
    }

    public void setPrice(double price){
        if(pricePair == null)
            pricePair = new PricePair(price, 0);
        pricePair.setPrice(price);
        if(this.shopType == ShopType.COMBO)
            this.step = ChatCreationStep.ITEM_PRICE_COMBO;
        else
            this.step = ChatCreationStep.FINISHED;
    }

    public void setPriceCombo(double priceCombo){
        if(pricePair == null)
            pricePair = new PricePair(0, priceCombo);
        pricePair.setPriceCombo(priceCombo);
        this.step = ChatCreationStep.FINISHED;
    }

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






