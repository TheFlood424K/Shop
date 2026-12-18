package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.ShopType;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Aggregates the transactions that happened at a player's shops (and to the player) while they were offline.
 * Scans the transaction log asynchronously to compute totals, per-item counts, and pre-formatted lore lines
 * for the offline-summary message shown when the player logs back in.
 */
public class OfflineTransactions {

    private UUID playerUUID;
    private long lastPlayed;
    private boolean isCalculating;
    private int numTransactions;
    private double totalProfit;
    private double totalSpent;
    private Map<ItemStack, Integer> itemsBought;
    private Map<ItemStack, Integer> itemsSold;

    private List<String> txStrings = new ArrayList<>();

    /**
     * Creates the aggregate for a player and immediately starts scanning the transaction log for their offline activity.
     *
     * @param playerUUID UUID of the player whose shops are being aggregated
     * @param lastPlayed the player's last-played timestamp, bounding which logged transactions count as offline
     */
    public OfflineTransactions(UUID playerUUID, long lastPlayed){
        this.playerUUID = playerUUID;
        this.lastPlayed = lastPlayed;
        calculate();
    }

    /**
     * Records one completed offline transaction as a lore line: loads the shop type's owner-side message,
     * formats it with a context carrying the purchaser, items, and location, and appends the legacy-serialized result.
     *
     * @param location location of the shop where the transaction happened
     * @param transactionType type of the shop that processed the transaction
     * @param price the transaction price (the barter quantity for barter shops)
     * @param purchaser the offline player who made the purchase or sale
     * @param amount amount of the item exchanged
     * @param itemSold the item that was bought or sold
     * @param barterItem the item used as currency for a barter transaction, or {@code null} otherwise
     */
    public void addTx(Location location, ShopType transactionType, double price, OfflinePlayer purchaser, int amount, ItemStack itemSold, ItemStack barterItem) {
        // load message and perform initial formatting
        String formattedMessage = ShopRevancedMessage.getMessageFromOrders(transactionType, "owner", price, amount);
        // Add rest of the formatting
        PlaceholderContext context = new PlaceholderContext();
        context.setOfflinePlayer(purchaser);
        context.setItem(itemSold);
        context.setBarterItem(barterItem);
        context.setLocation(location);
        formattedMessage = LegacyComponentSerializer.legacy('§').serialize(ShopRevancedMessage.format("• " + formattedMessage, context));
        txStrings.add(formattedMessage);
    }

    /**
     * Builds the hover lore for the offline-summary message from the recorded transaction lines.
     *
     * @return all recorded transaction lines joined with newlines
     */
    public String getTransactionsLore(){
        return String.join("\n", txStrings);
    }

    /**
     * Starts the offline-transaction scan by handing this aggregate to the log handler, which fills in the totals below.
     */
    private void calculate(){
        isCalculating = true;
        ShopRevanced.getPlugin().getLogHandler().calculateOfflineTransactions(this);
    }

    /**
     * @return UUID of the player whose offline activity this aggregate describes
     */
    public UUID getPlayerUUID(){
        return playerUUID;
    }

    /**
     * @return the player's last-played timestamp used to bound the scan
     */
    public long getLastPlayed(){
        return lastPlayed;
    }

    /**
     * @return {@code true} while the log handler is still computing the totals
     */
    public boolean isCalculating(){
        return isCalculating;
    }
    /**
     * Marks the scan as finished or still running; the log handler calls this once it has populated the totals.
     *
     * @param isCalculating whether the calculation is still in progress
     */
    public void setIsCalculating(boolean isCalculating){
        this.isCalculating = isCalculating;
    }
    /**
     * @return number of transactions completed while the player was offline
     */
    public int getNumTransactions(){
        return numTransactions;
    }
    /**
     * Sets the offline transaction count; called by the log handler when the scan completes.
     *
     * @param numTransactions number of offline transactions found
     */
    public void setNumTransactions(int numTransactions){
        this.numTransactions = numTransactions;
    }
    /**
     * @return currency the player's shops earned while they were offline
     */
    public double getTotalProfit(){
        return totalProfit;
    }
    /**
     * Sets the total currency earned by the player's shops while offline; called by the log handler.
     *
     * @param totalProfit total currency earned offline
     */
    public void setTotalProfit(double totalProfit){
        this.totalProfit = totalProfit;
    }
    /**
     * @return currency the player spent at other players' shops while offline
     */
    public double getTotalSpent(){
        return totalSpent;
    }
    /**
     * Sets the total currency the player spent offline; called by the log handler.
     *
     * @param totalSpent total currency spent offline
     */
    public void setTotalSpent(double totalSpent){
        this.totalSpent = totalSpent;
    }
    /**
     * @return items the player bought offline, keyed by item with the purchased quantity as value
     */
    public Map<ItemStack, Integer> getItemsBought(){
        return itemsBought;
    }
    /**
     * Sets the items bought while offline; called by the log handler.
     *
     * @param itemsBought map of bought item to quantity
     */
    public void setItemsBought(Map<ItemStack, Integer> itemsBought){
        this.itemsBought = itemsBought;
    }
    /**
     * @return items the player's shops sold offline, keyed by item with the sold quantity as value
     */
    public Map<ItemStack, Integer> getItemsSold(){
        return itemsSold;
    }
    /**
     * Sets the items sold while offline; called by the log handler.
     *
     * @param itemsSold map of sold item to quantity
     */
    public void setItemsSold(Map<ItemStack, Integer> itemsSold){
        this.itemsSold = itemsSold;
    }
}





