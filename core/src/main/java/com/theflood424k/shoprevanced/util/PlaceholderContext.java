package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.shop.AbstractShop;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Mutable carrier of the values a placeholder renderer can draw from when formatting a message:
 * the shop involved, the acting or referenced player, the traded and barter items, the shop creation
 * process, the offline-transaction summary, a generic count, and the shop location. Callers populate
 * only the fields relevant to the message being formatted; unpopulated values stay {@code null}.
 */
public class PlaceholderContext {
    private AbstractShop shop;
    private Player player;
    private OfflinePlayer offlinePlayer;
    private boolean forSign = false;
    private ItemStack item = null;
    private ItemStack barterItem = null;
    private ShopRevancedCreationProcess process;
    private OfflineTransactions offlineTransactions;
    private Location location;
    private int count;

    // Create empty Placeholder Context
    /**
     * Creates an empty context with no values populated; callers set the fields a given message needs.
     */
    public PlaceholderContext() { }

    /**
     * Sets the shop whose values (owner, price, stock, items) placeholders resolve against.
     *
     * @param shop the shop being described or interacted with
     */
    public void setShop(AbstractShop shop) {
        this.shop = shop;
    }

    /**
     * @return the shop whose values placeholders resolve against, or {@code null} if none was set
     */
    public AbstractShop getShop() {
        return shop;
    }

    /**
     * Sets the online player the message is being rendered for or about.
     *
     * @param player the acting player
     */
    public void setPlayer(Player player) {
        this.player = player;
    }
    /**
     * Sets an offline player reference for messages about a player who is not online (for example an offline purchaser).
     *
     * @param offlinePlayer the referenced offline player
     */
    public void setOfflinePlayer(OfflinePlayer offlinePlayer) {
        this.offlinePlayer = offlinePlayer;
    }

    /**
     * @return the online player set on this context, or {@code null}
     */
    public Player getPlayer() {
        return player;
    }
    /**
     * @return the offline player set on this context, or {@code null}
     */
    public OfflinePlayer getOfflinePlayer() {
        return offlinePlayer;
    }

    /**
     * Sets the traded item used by item placeholders such as [item] and [item amount].
     *
     * @param item the item being transacted
     */
    public void setItem(ItemStack item) {
        this.item = item;
    }

    /**
     * @return the traded item, or {@code null} if none was set
     */
    public ItemStack getItem() {
        return item;
    }

    /**
     * Sets the barter item used as currency by barter-shop placeholders such as [barter item].
     *
     * @param barterItem the item used as payment, or {@code null} for non-barter contexts
     */
    public void setBarterItem(ItemStack barterItem) { this.barterItem = barterItem; }

    /**
     * @return the barter payment item, or {@code null} if none was set
     */
    public ItemStack getBarterItem() { return barterItem; }

    /**
     * Sets the in-progress shop creation process so creation messages can resolve shop type, items, and clicked chest.
     *
     * @param process the ongoing shop creation process
     */
    public void setProcess(ShopRevancedCreationProcess process) {
        this.process = process;
    }

    /**
     * @return the ongoing shop creation process, or {@code null} outside of creation flows
     */
    public ShopRevancedCreationProcess getProcess() {
        return process;
    }

    /**
     * Sets the offline-transaction summary used by the [offline *] placeholders.
     *
     * @param offlineTransactions the player's aggregated offline transactions
     */
    public void setOfflineTransactions(OfflineTransactions offlineTransactions) {
        this.offlineTransactions = offlineTransactions;
    }

    /**
     * @return the aggregated offline transactions, or {@code null} outside the offline-summary flow
     */
    public OfflineTransactions getOfflineTransactions() {
        return offlineTransactions;
    }

    /**
     * Sets the generic count rendered by the [count] placeholder.
     *
     * @param count the count to render
     */
    public void setCount(int count) {
        this.count = count;
    }

    /**
     * @return the value rendered by the [count] placeholder
     */
    public int getCount() {
        return count;
    }

    /**
     * @return the location placeholders such as [world] and [location] resolve against, or {@code null}
     */
    public Location getLocation() { return location; }

    /**
     * Sets the location used by location placeholders, typically the shop sign or clicked chest.
     *
     * @param location the location to render
     */
    public void setLocation(Location location) { this.location = location; }

    /**
     * Flags that the formatted output is destined for a shop sign, so item names are trimmed to fit sign lines.
     *
     * @param forSign {@code true} when formatting sign text
     */
    public void setForSign(boolean forSign) {
        this.forSign = forSign;
    }

    /**
     * @return {@code true} if the output is being formatted for a shop sign rather than chat or a display
     */
    public boolean isForSign() {
        return forSign;
    }
}








