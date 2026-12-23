package com.theflood424k.shoprevanced.listener;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.display.AbstractDisplay;
import com.theflood424k.shoprevanced.util.*;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;


public class MiscListener implements Listener {

    public ShopRevanced plugin;

    public MiscListener(ShopRevanced instance) {
        plugin = instance;
    }

    public ShopRevancedCreationProcess getShopRevancedCreationProcess(Player player){
        return plugin.getShopCreationProcessManager().getShopRevancedCreationProcess(player);
    }

    public void removeShopRevancedCreationProcess(Player player){
        plugin.getShopCreationProcessManager().removeShopRevancedCreationProcess(player);
    }

    public void cancelShopRevancedCreationProcess(Player player){
        ShopRevancedCreationProcess process = plugin.getShopCreationProcessManager().getShopRevancedCreationProcess(player);
        if (process != null) {
            process.display.removeDisplayEntities(player, true);
            plugin.getShopCreationProcessManager().removeShopRevancedCreationProcess(player);
            // Send message that the creation was cancelled
            ShopRevancedMessage.sendMessage("interactionIssue", "createCancel", player, null);
        }

        // Remove player from creative selection if they are in it!
        // The Bukkit API can only change player game modes in a sync task, not an async task
        plugin.getFoliaLib().getScheduler().runLater(() -> {
            plugin.getCreativeSelectionListener().removePlayerFromCreativeSelection(player);
        }, 1);
    }

    public boolean isChestInShopRevancedCreationProcess(Location location) {
        return plugin.getShopCreationProcessManager().isChestInShopRevancedCreationProcess(location);
    }

    public ShopRevancedCreationProcess getShopRevancedCreationProcessByChest(Location location) {
        return plugin.getShopCreationProcessManager().getShopRevancedCreationProcessByChest(location);
    }

}







