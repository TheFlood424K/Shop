package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.event.PlayerCreateShopEvent;
import com.theflood424k.shoprevanced.event.PlayerInitializeShopEvent;
import com.theflood424k.shoprevanced.integration.TownyHook;
import com.theflood424k.shoprevanced.integration.WorldGuardHook;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.*;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Light;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.logging.Level;

public class ShopRevancedCreationUtil {

    private ShopRevanced plugin;
    private BlockFace[] wallFaces = new BlockFace[]{BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    public ShopRevancedCreationUtil(ShopRevanced plugin){
        this.plugin = plugin;
    }

    public BlockFace calculateBlockFaceForSign(Player player, Block chest, BlockFace facePreference){
        if(facePreference == BlockFace.UP || facePreference == BlockFace.DOWN)
            facePreference = BlockFace.NORTH;
        Block futureSign = chest.getRelative(facePreference);
        if(UtilMethods.materialIsNonIntrusive(futureSign.getType()))
            return facePreference;
        for(BlockFace face : wallFaces){
            futureSign = chest.getRelative(face);
            if(UtilMethods.materialIsNonIntrusive(futureSign.getType()))
                return face;
        }
        ShopRevancedMessage.sendMessage("interactionIssue", "signRoom", player, null);
        return null;
    }

    public boolean shopCanBeCreated(Player player, Block chest) {
        int numberOfShops = plugin.getShopRevancedHandler().getNumberOfShops(player);
        int buildPermissionNumber = plugin.getShopRevancedListener().getBuildLimit(player);

        if ((!plugin.usePerms() && !player.isOp()) || (plugin.usePerms() && !player.hasPermission("ShopRevanced.operator"))) {
            if (numberOfShops >= buildPermissionNumber) {
                ShopRevancedMessage.sendMessage("permission", "buildLimit", player, null);
                return false;
            }
        }

        if (plugin.getWorldBlacklist().contains(chest.getWorld().getName())) {
            if ((!plugin.usePerms() && !player.isOp()) || (plugin.usePerms() && !player.hasPermission("ShopRevanced.operator"))) {
                ShopRevancedMessage.sendMessage("interactionIssue", "worldBlacklist", player, null);
                return false;
            }
        }

        if (plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) {
            boolean canCreate = false;
            if(!player.hasPermission("ShopRevanced.create")){
                for(ShopType shopType : ShopType.values()){
                    if(player.hasPermission("ShopRevanced.create."+shopType.toString().toLowerCase()))
                        canCreate = true;
                }
            }
            else {
                canCreate = true;
            }
            if(!canCreate){
                ShopRevancedMessage.sendMessage("permission", "create", player, null);
                return false;
            }
        }


        //do a check for the WorldGuard region (optional hook)
        boolean canCreateShopInRegion = true;
        try {
            if(plugin.worldGuardExists()) {
                canCreateShopInRegion = WorldGuardHook.canCreateShop(player, chest.getLocation());
            }
        } catch (NoClassDefFoundError e) {
            //tried to hook world guard but it was not registered
            plugin.getLogger().log(Level.WARNING, "Failed to check WorldGuard region restrictions for shop creation", e);
        }

        //do a check for the Towny region (optional hook)
        try {
            if(plugin.hookTowny()) {
                canCreateShopInRegion = TownyHook.canCreateShop(player, chest.getLocation());
            }
        } catch (NoClassDefFoundError e) {
            //tried to hook towny but it was not registered
            plugin.getLogger().log(Level.WARNING, "Failed to check Towny region restrictions for shop creation", e);
        }

        if (!canCreateShopInRegion) {
            ShopRevancedMessage.sendMessage("interactionIssue", "regionRestriction", player, null);
            return false;
        }

        return true;
    }

    public AbstractShop createShop(Player player, Block chestBlock, Block signBlock, PricePair pricePair, int amount, boolean isAdmin, ShopType type, BlockFace signDirection, boolean isFakeSign){
        String playerMessage = null;
        if(type == null)
            type = ShopType.SELL;
        final AbstractShop shop = AbstractShop.create(signBlock.getLocation(), player.getUniqueId(), pricePair.getPrice(), pricePair.getPriceCombo(), amount, isAdmin, type, signDirection);
        shop.setFakeSign(isFakeSign);

        if (plugin.usePerms()) {
            if (!(player.hasPermission("ShopRevanced.create." + type.toString().toLowerCase()) || player.hasPermission("ShopRevanced.create")))
                playerMessage = ShopRevancedMessage.getUnformattedMessage("permission", "create");
        }

        if (type == ShopType.GAMBLE) {
            isAdmin = true;
            shop.setAdmin(true);
            if ((plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && !player.isOp())) {
                playerMessage = ShopRevancedMessage.getUnformattedMessage("permission", "create");
            }
        }

        // Admin shops bypass economy and stock limits, so creation is restricted to operators.
        // This covers non-GAMBLE admin shops created via the admin keyword on a sign or in chat.
        if (isAdmin) {
            boolean isOperator = (!plugin.usePerms() && player.isOp())
                    || (plugin.usePerms() && player.hasPermission("ShopRevanced.operator"));
            if (!isOperator) {
                playerMessage = ShopRevancedMessage.getUnformattedMessage("permission", "create");
            }
        }

        //if players must pay to create shops, check that they have enough money first
        double cost = plugin.getCreationCost();
        if (cost > 0) {
            if (!EconomyUtils.hasSufficientFunds(player, player.getInventory(), cost)) {
                playerMessage = ShopRevancedMessage.getUnformattedMessage("interactionIssue", "createInsufficientFunds");
            }
        }

        // The operator/admin check must NOT clear a denial set above for non-operator admin-shop
                // creation. Only clear the message when the player is actually authorized to create this
                // shop: an operator bypasses the admin gate, and a non-admin shop type is permitted for
                // anyone who already passed the create-permission check (playerMessage == null there).
                boolean isOperator = (!plugin.usePerms() && player.isOp())
                        || (plugin.usePerms() && player.hasPermission("ShopRevanced.operator"));
                if (isOperator && !isAdmin) {
            playerMessage = null;
        }

        //prevent players (even if they are OP) from creating a ShopRevanced on a double chest with another player
        AbstractShop existingShop = plugin.getShopRevancedHandler().getShopByChest(chestBlock);
        if (existingShop != null && !existingShop.isAdmin()) {
            if (!existingShop.getOwnerUUID().equals(player.getUniqueId())) {
                playerMessage = ShopRevancedMessage.getUnformattedMessage("interactionIssue", "createOtherPlayer");
            }
        }

        if (playerMessage != null) {
            if(!playerMessage.isEmpty())
                ShopRevancedMessage.sendMessage(playerMessage, player, shop);
            return null;
        }

        //removed all the direction checking code. just make sure its a container
        //make sure that the sign is in front of the chest, unless it is a shulker box
        if (chestBlock.getState() instanceof Container) {
            existingShop = plugin.getShopRevancedHandler().getShopByChest(chestBlock);
            if (existingShop != null) {
                //if the block they are adding a sign to is already a ShopRevanced, do not let them
                if (chestBlock.getLocation().equals(existingShop.getChestLocation())) {
                    ShopRevancedMessage.sendMessage("interactionIssue", "createOtherPlayer", player, shop);
                    return null;
                }
            }


            if (!(signBlock.getBlockData() instanceof WallSign)) {
                if (!signBlock.getType().toString().contains("_SIGN")) {
                    return null;
                }
                String wallSignString = signBlock.getType().toString().replaceAll("_SIGN", "_WALL_SIGN");
                signBlock.setType(Material.valueOf(wallSignString));

                Directional wallSignData = (Directional) signBlock.getBlockData();
                wallSignData.setFacing(signDirection);
                signBlock.setBlockData(wallSignData);
            }
            Sign signBlockState = (Sign) signBlock.getState();
            signBlockState.update();

            shop.setAdmin(isAdmin);
            boolean loaded = shop.load();
            if (!loaded) {
                plugin.getLogger().warning("ShopRevanced creation failed, unable to load the ShopRevanced. Aborting ShopRevanced creation."); // only seen this happen in tests
                return null;
            }

            PlayerCreateShopEvent e = new PlayerCreateShopEvent(player, shop);
            plugin.getServer().getPluginManager().callEvent(e);

            plugin.getLogHandler().logAction(player, shop, ShopActionType.CREATE);

            if (e.isCancelled())
                return null;

            if (plugin.getDisplayLightLevel() > 0) {
                Block displayBlock = shop.getChestLocation().getBlock().getRelative(BlockFace.UP);
                if (UtilMethods.materialIsNonIntrusive(displayBlock.getType())) {
                    displayBlock.setType(Material.LIGHT);
                    Light data = (Light) displayBlock.getBlockData();
                    data.setLevel(plugin.getDisplayLightLevel());
                    displayBlock.setBlockData(data);
                }
            }

            if (type == ShopType.GAMBLE) {
                shop.setItemStack(plugin.getGambleDisplayItem());
                shop.setAmount(1);
                plugin.getShopRevancedHandler().addShop(shop);
                shop.getDisplay().setType(DisplayType.LARGE_ITEM, false);

                plugin.getShopRevancedCreationUtil().sendCreationSuccess(player, shop);
                plugin.getLogHandler().logAction(player, shop, ShopActionType.INIT);
                return null;
            }

            plugin.getShopRevancedHandler().addShop(shop);
            plugin.getLogger().trace("[ShopRevancedCreationUtil.createShop] updateSign");
            shop.updateSign();
        }
        return shop;
    }

    public void cleanupShopRevancedCreationProcess(Player player){
        ShopRevancedCreationProcess process = plugin.getShopCreationProcessManager().getShopRevancedCreationProcess(player);
        if (process != null) {
            process.cleanup();
            plugin.getShopCreationProcessManager().removeShopRevancedCreationProcess(player);
        }
    }

    public void sendCreationSuccess(Player player, AbstractShop shop){
        if (shop.getDisplay() != null) shop.getDisplay().spawn(player);
        plugin.getLogger().trace("[ShopRevancedCreationUtil.sendCreationSuccess] updateSign");
        shop.updateSign(true);
        shop.setNeedsSave(true);
        ShopRevancedMessage.sendMessage(shop.getType().toString(), "create", player, shop);
        shop.sendEffects(true, player);
        // Save the ShopRevanced to disk 
        // TODO: We should move this save trigger elsewhere, it doesn't belong in `sendCreationSuccess`,
        //       it is currently non-intuitive that this is the method to save a ShopRevanced when it is created.
        //       We should move it elsewhere.
        plugin.getShopRevancedHandler().saveShops(shop.getOwnerUUID(), true);
        // Cleanup the ShopRevanced creation process
        cleanupShopRevancedCreationProcess(player);
    }

    public boolean itemsCanBeInitialized(Player player, ItemStack itemStack, ItemStack barterItemStack){
        boolean isAdmin = (!plugin.usePerms() && player.isOp()) || (plugin.usePerms() && player.hasPermission("ShopRevanced.operator"));

        //if the item is on the DENY LIST or the item is not on the ALLOW LIST, don't let player initialize with it
        // Only perform this check for non admins
        if (!isAdmin) {
            boolean passesItemList = plugin.getShopRevancedHandler().passesItemListCheck(itemStack);
            if (!passesItemList) {
                ShopRevancedMessage.sendMessage("interactionIssue", "itemListDeny", player, null);
                return false;
            }
        }

        // Always perform this check, even if admin!
        if (InventoryUtils.itemstacksAreSimilar(itemStack, barterItemStack)) {
            ShopRevancedMessage.sendMessage("interactionIssue", "sameItem", player, null);
            return false;
        }
        return true;
    }

    public boolean initializeShop(AbstractShop shop, Player player , ItemStack item, ItemStack barterItem){
        if (!player.getUniqueId().equals(shop.getOwnerUUID())) {
            //do not allow non operators to initialize other player's shops
            if((!plugin.usePerms() && !player.isOp()) || (plugin.usePerms() && !player.hasPermission("ShopRevanced.operator"))) {
                ShopRevancedMessage.sendMessage("interactionIssue", "initialize", player, shop);
                shop.sendEffects(false, player);
                return false;
            }
        }

        if (item.getType() == Material.AIR) {
            return false;
        }

        if(plugin.getDisplayType() != DisplayType.NONE) {
            //make sure there is room above the ShopRevanced for the display
            Block aboveShop = shop.getChestLocation().getBlock().getRelative(BlockFace.UP);
            if (!UtilMethods.materialIsNonIntrusive(aboveShop.getType())) {
                if(plugin.forceDisplayToNoneIfBlocked()){
                    shop.getDisplay().setType(DisplayType.NONE, false);
                }
                else {
                    ShopRevancedMessage.sendMessage("interactionIssue", "displayRoom", player, shop);
                    shop.sendEffects(false, player);
                    return false;
                }
            }
        }

        //if players must pay to create shops, remove money first
        double cost = plugin.getCreationCost();
        // Check if the ShopRevanced is not an admin ShopRevanced and if the ShopRevanced is not a barter ShopRevanced or the barter item is not null
        // When creating a barter ShopRevanced with a sign, initializeShop is called twice, we only want to charge them once both items are selected
        if(cost > 0 && !shop.isAdmin() && !(shop.getType() == ShopType.BARTER && barterItem == null)){
            boolean removed = EconomyUtils.removeFunds(player, player.getInventory(), cost);
            if(!removed){
                ShopRevancedMessage.sendMessage("interactionIssue", "createInsufficientFunds", player, shop);
                shop.sendEffects(false, player);
                return false;
            }
        }

        try {
            //stop the edge case of shulker boxes being able to be used in shulker chests
            if (Tag.SHULKER_BOXES.isTagged(item.getType())) {
                if (shop.getChestLocation().getBlock().getState() instanceof ShulkerBox) {
                    return false;
                }
            }
        } catch (NoSuchFieldError e) {}

        if(!itemsCanBeInitialized(player, item, barterItem)){
            shop.sendEffects(false, player);
            return false;
        }

        if (shop.getItemStack() == null && item != null) {

            PlayerInitializeShopEvent e = new PlayerInitializeShopEvent(player, shop);
            Bukkit.getServer().getPluginManager().callEvent(e);

            if(e.isCancelled())
                return false;

            shop.setItemStack(item);

            ShopRevancedCreationProcess process = plugin.getShopCreationProcessManager().getShopRevancedCreationProcess(player);
            if (shop.getType() == ShopType.BARTER && barterItem == null) {
                ShopRevancedMessage.sendMessage(shop.getType().toString(), "initializeInfo", player, shop);
                process.setStep(ShopRevancedCreationProcess.ChatCreationStep.SIGN_BARTER_ITEM);
                process.displayFloatingText(shop.getType().toString(), "initializeBarter");
                if(plugin.allowCreativeSelection()) {
                    ShopRevancedMessage.sendMessage("BUY", "initializeAlt", player, shop);
                }
            }
            else if(shop.getType() != ShopType.BARTER){
                return true;
            }
        }
        if (shop.getSecondaryItemStack() == null && barterItem != null) {

                PlayerInitializeShopEvent e = new PlayerInitializeShopEvent(player, shop);
                Bukkit.getServer().getPluginManager().callEvent(e);

                if(e.isCancelled())
                    return false;

                shop.setSecondaryItemStack(barterItem);
                return true;
        }
        return false;
    }

    public ShopType getShopType(String input){
        ShopType type = null;
        if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("BUY")))
            type = ShopType.BUY;
        else if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("BARTER")))
            type = ShopType.BARTER;
        else if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("GAMBLE")))
            type = ShopType.GAMBLE;
        else if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("COMBO")))
            type = ShopType.COMBO;
        else if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("SELL")))
            type = ShopType.SELL;
        return type;
    }

    public double getShopPrice(Player player, String input, ShopType shopType){
        double price = 0;
        if (plugin.getCurrencyType() == CurrencyType.VAULT) {
            try {
                double multiplyValue = UtilMethods.getMultiplyValue(input);
                String line3 = UtilMethods.cleanNumberText(input);

                if (line3.contains("."))
                    price = Double.parseDouble(line3);
                else
                    price = Long.parseLong(line3);

                price *= multiplyValue;
            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return -1;
            }
        } else {
            try {
                String line3 = UtilMethods.cleanNumberText(input);
                price = Long.parseLong(line3);

            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return -1;
            }
        }
        //only allow price to be zero if the type is selling
        if (price < 0 || (price == 0 && shopType == ShopType.BARTER)) {
            ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
            return -1;
        }
        return price;
    }

    public double getShopPriceCombo(Player player, String input, ShopType shopType){
        double priceCombo = 0;
        if (plugin.getCurrencyType() == CurrencyType.VAULT) {
            try {
                double multiplyValue = UtilMethods.getMultiplyValue(input);
                String line3 = UtilMethods.cleanNumberText(input);

                if (line3.contains("."))
                    priceCombo = Double.parseDouble(line3);
                else
                    priceCombo = Long.parseLong(line3);

                priceCombo *= multiplyValue;

            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return -1;
            }
        } else {
            try {
                String line3 = UtilMethods.cleanNumberText(input);
                priceCombo = Long.parseLong(line3);
            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return -1;
            }
        }
        return priceCombo;
    }

    public PricePair getShopPricePair(Player player, String input, ShopType shopType){
        double price = 0;
        double priceCombo = 0;
        if (plugin.getCurrencyType() == CurrencyType.VAULT) {
            try {
                double multiplyValue = UtilMethods.getMultiplyValue(input);
                String line3 = UtilMethods.cleanNumberText(input);

                String[] multiplePrices = line3.split(" ");
                if (multiplePrices.length > 1) {
                    if (multiplePrices[0].contains("."))
                        price = Double.parseDouble(multiplePrices[0]);
                    else
                        price = Long.parseLong(multiplePrices[0]);

                    if (multiplePrices[1].contains("."))
                        priceCombo = Double.parseDouble(multiplePrices[1]);
                    else
                        priceCombo = Long.parseLong(multiplePrices[1]);
                } else {
                    if (line3.contains("."))
                        price = Double.parseDouble(line3);
                    else
                        price = Long.parseLong(line3);
                }

                price *= multiplyValue;
                priceCombo *= multiplyValue;

            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return null;
            }
        } else {
            try {
                String line3 = UtilMethods.cleanNumberText(input);

                String[] multiplePrices = line3.split(" ");
                if (multiplePrices.length > 1) {
                    price = Long.parseLong(multiplePrices[0]);
                    priceCombo = Long.parseLong(multiplePrices[1]);
                } else {
                    price = Long.parseLong(line3);
                }
            } catch (NumberFormatException e) {
                ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
                return null;
            }
        }
        //only allow price to be zero if the type is selling
        if (price < 0 || (price == 0 && shopType == ShopType.BARTER)) {
            ShopRevancedMessage.sendMessage("interactionIssue", "line3", player, null);
            return null;
        }
        return new PricePair(price, priceCombo);
    }

    public boolean getShopIsAdmin(String input){
        if (input.toLowerCase().contains(ShopRevancedMessage.getCreationWord("ADMIN")))
            return true;
        return false;
    }
}








