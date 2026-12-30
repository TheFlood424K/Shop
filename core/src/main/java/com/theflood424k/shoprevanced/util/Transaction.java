package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.debug.DebugBridge;
import com.theflood424k.shoprevanced.event.PlayerExchangeShopEvent;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ComboShop;
import com.theflood424k.shoprevanced.shop.GambleShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * One attempted exchange between a player and a shop. Determines who buys and who sells for the shop type
 * (including combo, barter, and gamble special cases), negotiates how much can actually be traded, verifies
 * funds, stock, inventory space, and third-party cancellation, then executes the swap with step-by-step
 * rollback of funds and items if a later step fails. The shop's reentrancy guard is owned by
 * {@code TransactionHandler}, which marks this instance as the guard owner via {@code setGuardOwner}.
 */
public class Transaction {
    private Player player;
    private AbstractShop shop;
    private ShopType transactionType;

    // True while this transaction owns the shop's reentrancy guard. verify() uses this to avoid
    // rejecting the very transaction that set shop.setPerformingTransaction(true).
    private boolean guardOwner;

    private TransactionError error;

    // The buyer in the transaction
    private TransactionParty buyer;
    // The seller in the transaction
    private TransactionParty seller;

    // The original price of the transaction in currency (single qty)
    private double originalPrice;
    // The current price of the tx, might be a higher or lower quantity than originalPrice
    private double price;

    // The item that is being sold in the transaction
    private ItemStack itemBeingSold;
    private ItemStack paymentItem;
    private boolean unresolvedHead;
    // The original amount of the item being sold (single qty)
    private int originalAmountBeingSold;
    // The amount of the item being sold in the tx, might be a higher or lower quantity than originalAmountBeingSold
    private int amountBeingSold;

    /**
     * Builds the transaction for the acting player and shop, assigning the buyer and seller parties per shop type:
     * combo shops price the player's side with the type-specific buy/sell price, gamble shops roll their item
     * immediately, and barter shops pay with the shop's secondary item. Snapshots the original price and amount
     * so later negotiation can be reported against them.
     *
     * @param player the player performing the transaction
     * @param shop the shop being traded with
     * @param transactionType the type of transaction requested
     */
    public Transaction(Player player, AbstractShop shop, ShopType transactionType) {
        this.error = null;

        this.player = player;
        this.shop = shop;
        this.transactionType = transactionType;

        this.price = shop.getPrice();
        this.itemBeingSold = shop.getItemStack();
        if (shop.getType() != ShopType.GAMBLE) {
            resolveHeadIdentity(this.itemBeingSold, shop.getPendingHeadOwner());
        }
        this.amountBeingSold = shop.getAmount();
        if (shop.getType() == ShopType.BARTER) {
            this.paymentItem = shop.getSecondaryItemStack();
            resolveHeadIdentity(this.paymentItem, shop.getPendingBarterHeadOwner());
        }

        if (shop instanceof ComboShop) {
            // From players perspective, they are selling to the ShopRevanced
            if (transactionType == ShopType.BUY) {
                this.buyer = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory());
                this.seller = new TransactionParty(true, false, player, player.getInventory());
                // Player is selling to ShopRevanced, so ShopRevanced pays the buy price
                this.price = ((ComboShop) shop).getPriceBuy();
            } 
            // From players perspective, they are buying from the ShopRevanced
            else if (transactionType == ShopType.SELL) {
                this.buyer = new TransactionParty(true, false, player, player.getInventory());
                this.seller = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory());
                // Player is buying from ShopRevanced, so player pays the sell price
                this.price = ((ComboShop) shop).getPriceSell();
            }
        }
        else if (transactionType == ShopType.GAMBLE) {
            this.buyer = new TransactionParty(true, false, player, player.getInventory());
            this.seller = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory());

            ((GambleShop) shop).setGambleItem();
            this.itemBeingSold = ((GambleShop) shop).getGambleItem();
            this.amountBeingSold = ((GambleShop) shop).getGambleItem().getAmount();
        }
        else if (shop.getType() == ShopType.BARTER) {
            // Player is buying from the ShopRevanced!
            // The buyer is going to use an item for their currency/payment
            this.buyer = new TransactionParty(true, false, player, player.getInventory(), this.paymentItem);
            this.seller = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory(), this.paymentItem);
        }
        else if (transactionType == ShopType.BUY) {
            // ShopRevanced is buying from the player
            this.buyer = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory());
            this.seller = new TransactionParty(true, false, player, player.getInventory());
        }
        else if (transactionType == ShopType.SELL) {
            // ShopRevanced is selling to the player
            this.buyer = new TransactionParty(true, false, player, player.getInventory());
            this.seller = new TransactionParty(false, shop.isAdmin(), shop.getOwner(), shop.getInventory());
        }

        // Store the original values for the price/amount that comes from the ShopRevanced directly
        // the price and amountBeingSold variables will change if there is a higher or lower qty being transacted
        // i.e. a partial sale, or a sale of a full stack of items
        this.originalPrice = this.price;
        this.originalAmountBeingSold = this.amountBeingSold;
        if (this.unresolvedHead) this.error = TransactionError.CANCELLED;
    }

    private void resolveHeadIdentity(ItemStack item, java.util.UUID owner) {
        if (owner == null) return;
        if (!PlayerHeadCache.attachCompleteProfile(item, owner)) {
            unresolvedHead = true;
            PlayerHeadCache.requestResolution(owner);
        }
    }

    /**
     * Negotiates without a requested quantity, letting the price negotiator settle on the maximum amount
     * the buyer can afford and the seller can supply.
     */
    public void negotiatePurchase() {
        this.negotiatePurchase(-1);
    }

    // Calculate the maximum amount the transaction can spend/purchase
    /**
     * Recomputes the transactable amount and total price through {@link PriceNegotiator}, based on the buyer's
     * funds, the seller's stock, and the plugin's partial-sale and fractional-currency settings. Gamble shops
     * are skipped (their amount is fixed) and free shops keep a zero price with the shop's full amount.
     *
     * @param desiredAmount the quantity the player asked for, or a negative value to negotiate the maximum possible
     */
    public void negotiatePurchase(int desiredAmount) {
        if (unresolvedHead) {
            setError(TransactionError.CANCELLED);
            return;
        }
        // Don't perform this processing if we are a gamble ShopRevanced!
        if (shop.getType() == ShopType.GAMBLE) { return; }
        // Handle free transactions
        if (shop.getPrice() == 0) {
            this.price = 0;
            this.amountBeingSold = this.shop.getAmount();
            return;
        }

        PriceNegotiator negotiator = new PriceNegotiator(
            this.originalPrice, 
            this.originalAmountBeingSold, 
            ShopRevanced.getPlugin().getAllowFractionalCurrency()
        );

        negotiator.negotiatePurchase(
                ShopRevanced.getPlugin().getAllowPartialSales(),
                this.buyer.getAvailableFunds(),
                this.seller.getInventoryQuantity(this.itemBeingSold),
                desiredAmount
        );

        this.amountBeingSold = negotiator.getAmountBeingSold();
        this.price = negotiator.getPrice();

        DebugBridge.get().transactionDiagnostics().onNegotiationComplete(
                this.amountBeingSold, this.price, this.originalAmountBeingSold, this.originalPrice);
    }

    // Mark this transaction as the owner of the shop's reentrancy guard. Set to true by
        // TransactionHandler.executeTransactionSequence() before verify() runs, and reset to false
        // in its finally block. verify() uses this flag to avoid rejecting the transaction that set
        // shop.setPerformingTransaction(true) — otherwise the guard would self-cancel the first tx.
        public void setGuardOwner(boolean guardOwner) { this.guardOwner = guardOwner; }

        // Verify there are no errors with the transaction, note, you must run negotiatePurchase before verifying!
        /**
         * Runs every pre-trade check and settles the transaction's error state: the shop's reentrancy guard
         * (non-owner transactions are cancelled while the guard is held), buyer funds, seller stock, inventory
         * space on both sides, sanity of the negotiated values, and cancellation by other plugins via
         * {@link PlayerExchangeShopEvent}. Must be called after {@link #negotiatePurchase(int)}.
         *
         * @return the resulting {@link TransactionError} — {@code NONE} when the transaction may proceed
         */
    public TransactionError verify() {
        // Check if the transaction has already been cancelled
        if (this.error == TransactionError.CANCELLED) { return this.error; }

        // Don't process another transaction if there is one in progress!
            // The flag is set by TransactionHandler.executeTransactionSequence() before verify() is
            // called, so a concurrent transaction on the same shop is rejected. The transaction that
            // set the flag marks itself as the guard owner (setGuardOwner(true)) so verify() does not
            // reject its own transaction — otherwise the guard would self-cancel the first transaction.
            if (shop.isPerformingTransaction() && !this.guardOwner) { return this.setError(TransactionError.CANCELLED); }

        // Check if the buyer has enough funds to pay for the tx
        if (this.buyer.getAvailableFunds() < this.price) {
            // Failed Verification: The buyer does not have enough funds to pay for the transaction!
            if (this.buyer.isPlayer()) {
                return this.setError(TransactionError.INSUFFICIENT_FUNDS_PLAYER);
            } else {
                // Failed Verification: The buyer does not have enough funds to pay for the transaction!
                shop.updateStock(); // Update sign to show out of stock in case we were out of sync and the shop showed as in-stock
                return this.setError(TransactionError.INSUFFICIENT_FUNDS_SHOP);
            }
        }

        // Check if seller has enough items to sell
        if (this.seller.getInventoryQuantity(this.itemBeingSold) < this.amountBeingSold) {
            // Failed Verification: There was not enough items in the sellers inventory to cover the transaction
            if (this.seller.isPlayer()) {
                return this.setError(TransactionError.INSUFFICIENT_FUNDS_PLAYER);
            } else {
                shop.updateStock(); // Update sign to show out of stock in case we were out of sync and the shop showed as in-stock
                return this.setError(TransactionError.INSUFFICIENT_FUNDS_SHOP);
            }
        }

        // Create the item being sold and set the amount we are selling in the tx
        ItemStack itemToBeAdded = this.itemBeingSold.clone();
        itemToBeAdded.setAmount(this.amountBeingSold);
        // Check if the buyer has inventory space to receive the item
        if (!this.buyer.hasRoomForItem(itemToBeAdded)) {
            // Failed Verification: The buyer does not have space to receive the item being bought
            if (this.buyer.isPlayer()) { return this.setError(TransactionError.INVENTORY_FULL_PLAYER); }
            else {  return this.setError(TransactionError.INVENTORY_FULL_SHOP); }
        }

        // Check if the seller can accept the payment amount, aka if they have space for a currency item to be place into their inventory
        if (!this.seller.canAcceptPayment(this.price)) {
            // Failed Verification: The buyer does not have space to receive the item being bought
            if (this.seller.isPlayer()) { return this.setError(TransactionError.INVENTORY_FULL_PLAYER); }
            else { return this.setError(TransactionError.INVENTORY_FULL_SHOP); }
        }

        // Check if the negotiation resulted in invalid values (-1, indicating insufficient inventory/funds)
        // This check comes after the specific checks above, so it handles cases where PriceNegotiator
        // determined the transaction was invalid for other reasons (e.g., partial sales restrictions)
        // Allow (price == 0) for "free" price transactions
        if (this.price < 0 || this.amountBeingSold <= 0) {
            // Failed Verification: The negotiation determined the transaction is not possible
            shop.updateStock(); // Update sign to show out of stock in case we were out of sync
            return this.setError(TransactionError.INSUFFICIENT_FUNDS_SHOP);
        }

        // Check if any other plugins want to cancel the transaction
        PlayerExchangeShopEvent e = new PlayerExchangeShopEvent(player, shop);
        Bukkit.getPluginManager().callEvent(e);
        if(e.isCancelled()) {
            DebugBridge.get().transactionDiagnostics().onCancelledByPluginHook();
            return this.setError(TransactionError.CANCELLED);
        }

        // There were no errors, so we are good to proceed!
        DebugBridge.get().transactionDiagnostics().onVerified();
        return this.setError(TransactionError.NONE);
    }

    /**
     * Verifies the transaction and, on success, performs the swap: buyer pays, seller is paid, seller's item
     * is deducted, and the buyer receives it — with each completed step rolled back if a later step fails.
     * Gamble shops instead shuffle their displayed item and finish; other shops refresh their sign stock.
     * Does not touch the shop's reentrancy guard, which is owned by {@code TransactionHandler}.
     *
     * @return {@code NONE} on success, otherwise the {@link TransactionError} that aborted the transaction
     */
    public TransactionError execute() {
        // Check to see if we had any errors, you must do this before performing the transaction!
        // NOTE: the shop's reentrancy guard flag (shop.setPerformingTransaction) is owned solely by
        // TransactionHandler.executeTransactionSequence(), which sets it before verify() and resets it
        // in its own finally block. execute() must NOT also set/reset the flag: doing so created a
        // redundant set and, worse, a window between execute()'s inner finally and the handler's outer
        // finally where a concurrent transaction could slip through verify(). verify() already rejects
        // any transaction whose guardOwner is false while the flag is set, so the guard is enforced
        // here without execute() touching the flag.
        if (this.verify() != TransactionError.NONE) { return this.error; }

        // Perform the transaction, we are fully verified, so we can just directly run through the transaction
        ItemStack itemSold = this.itemBeingSold.clone();
        itemSold.setAmount(this.amountBeingSold);

        // Swap funds: buyer pays seller
        boolean paymentTaken = this.buyer.deductFunds(this.price);
        if (!paymentTaken) {
            if (this.buyer.isPlayer()) { return this.setError(TransactionError.INSUFFICIENT_FUNDS_PLAYER); }
            else { return this.setError(TransactionError.INSUFFICIENT_FUNDS_SHOP); }
        }

        // Pay the seller the funds. If this fails (partial failure), roll back the buyer's payment.
        boolean fundsDeposited = this.seller.depositFunds(this.price);
        if (!fundsDeposited) {
            rollbackFunds(this.buyer, this.price);
            return this.setError(TransactionError.INVENTORY_FULL_SHOP);
        }

        // Swap Item: seller gives item to buyer. If either side fails, roll back everything.
        boolean itemDeducted = this.seller.deductItem(itemSold);
        if (!itemDeducted) {
            rollbackFunds(this.buyer, this.price);
            recoverFunds(this.seller, this.price);
            return this.setError(TransactionError.INSUFFICIENT_FUNDS_SHOP);
        }

        boolean itemDeposited = this.buyer.depositItem(itemSold);
        if (!itemDeposited) {
            rollbackFunds(this.buyer, this.price);
            recoverFunds(this.seller, this.price);
            this.seller.depositItem(itemSold);
            return this.setError(TransactionError.INVENTORY_FULL_PLAYER);
        }

        // Special handling for Gamble shops!
        if (shop.getType() == ShopType.GAMBLE) {
            // Cycle display to show won item
            if (shop instanceof GambleShop) { ((GambleShop) shop).shuffleGambleItem(player); }
            // Exit early
        return this.setError(TransactionError.NONE);
        }

        shop.updateStock();

        // Successful!
        return this.setError(TransactionError.NONE);
    }

    // Logs a warning if the refund itself partially fails.
    /**
     * Refunds currency to a party after a failed execution step, logging a warning if the refund
     * cannot be deposited (for example because their inventory is full).
     *
     * @param party the party to refund
     * @param amount the currency amount to refund
     */
    private void rollbackFunds(TransactionParty party, double amount) {
        boolean refunded = party.depositFunds(amount);
        if (!refunded) {
            ShopRevanced.getPlugin().getLogger().warning(
                    "Transaction rollback: could not refund " + amount + " to " + party + " (inventory may be full)");
        }
    }

    // Attempt to take funds back from a party (reverse a deposit). Used for rollback on partial failure.
    // Logs a warning if the recovery itself partially fails.
    /**
     * Takes currency back from a party to reverse an earlier deposit during rollback, logging a warning
     * if the funds cannot be recovered.
     *
     * @param party the party to recover currency from
     * @param amount the currency amount to recover
     */
    private void recoverFunds(TransactionParty party, double amount) {
        boolean recovered = party.deductFunds(amount);
        if (!recovered) {
            ShopRevanced.getPlugin().getLogger().warning(
                    "Transaction rollback: could not recover " + amount + " from " + party + " (insufficient funds)");
        }
    }

    /**
     * @return the player performing this transaction
     */
    public Player getPlayer() {
        return player;
    }

    /**
     * @return the shop this transaction trades with
     */
    public AbstractShop getShop() {
        return shop;
    }

    /**
     * @return the transaction type this transaction was constructed with
     */
    public ShopType getType() {
        return transactionType;
    }

    /**
     * @return a defensive clone of the item being sold, sized to the negotiated amount
     */
    public ItemStack getItemStack() {
        ItemStack item = this.itemBeingSold.clone();
        item.setAmount(this.amountBeingSold);
        return item;
    }

    /**
     * @return the amount of the item being sold after negotiation
     */
    public int getAmount() {
        return this.amountBeingSold;
    }

    /**
     * @return the transaction's current error state, or {@code null} before verification runs
     */
    public TransactionError getError(){
        return error;
    }

    /**
     * @return the total price after negotiation (the barter quantity for barter shops)
     */
    public double getPrice(){
        return price;
    }

    // Gets a Map of both items in the transaction, for logging purposes
    /**
     * Builds a log-friendly map of everything this transaction exchanges: the traded item keyed to its
     * negotiated amount, plus the shop's secondary (barter/currency) item keyed to the price when one exists.
     *
     * @return map of exchanged item to quantity (or price for the barter item)
     */
    public Map<ItemStack, Integer> getItems() {
        Map<ItemStack, Integer> items = new HashMap<>();
        items.put(this.itemBeingSold, this.amountBeingSold);
        if (this.paymentItem != null) { items.put(this.paymentItem, (int) this.price); }
        return items;
    }

    /**
     * Records the transaction's error state and reports it to the debug bridge. Returns the same error so
     * callers can write {@code return setError(...)} directly.
     *
     * @param error the error to record
     * @return the error that was just set
     */
    public TransactionError setError(TransactionError error){
        DebugBridge.get().transactionDiagnostics().onError(error);
        this.error = error;
        return this.error;
    }

    /**
     * Renders the transaction for debugging: type, negotiated price and amount, item, buyer/seller parties,
     * player, and shop. The original price and amount are included only when negotiation changed them
     * (partial sales or stack-size adjustments).
     *
     * @return a debug representation of this transaction
     */
    @Override
    public String toString() {
        return "Transaction{" +
                "type=" + transactionType +
                (price != originalPrice ? ", originalPrice=" + originalPrice : "") +
                (amountBeingSold != originalAmountBeingSold ? ", originalAmountBeingSold=" + originalAmountBeingSold : "") +
                ", price=" + price +
                ", amountBeingSold=" + amountBeingSold +
                ", itemBeingSold=" + itemBeingSold +
                ", buyer=" + buyer +
                ", seller=" + seller +
                ", player=" + player +
                ", shop=" + shop +
                '}';
    }
}






