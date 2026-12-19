package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.util.EconomyUtils;
import com.theflood424k.shoprevanced.util.ShopRevancedMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PayCommand extends BukkitCommand {

    private final ShopRevanced plugin;

    public PayCommand(ShopRevanced instance) {
        super("pay", "Pay another player", "/pay <player> <amount>", List.of());
        this.setPermission("eco.pay");
        this.plugin = instance;
        try {
            register();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void register() {
        Bukkit.getCommandMap().register("pay", this);
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        // Check permission
        if (!sender.hasPermission("eco.pay")) {
            sendNoPermission(sender);
            return true;
        }

        // Must be a player to send money (console cannot have an economy balance)
        if (!(sender instanceof Player)) {
            sender.sendMessage("[Shop] Only players can use the /pay command.");
            return true;
        }

        Player player = (Player) sender;

        // Validate arguments
        if (args.length != 2) {
            sendUsage(player);
            return true;
        }

        String targetName = args[0];
        String amountStr = args[1];

        // Parse amount
        double amount;
        try {
            amount = Double.parseDouble(amountStr);
        } catch (NumberFormatException e) {
            sendMessage("pay", "invalid_amount", player);
            return true;
        }

        if (amount <= 0) {
            sendMessage("pay", "amount_must_be_positive", player);
            return true;
        }

        // Find target player (online or offline)
        OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        if (target == null || (!target.hasPlayedBefore() && !target.isOnline())) {
            String message = ShopRevancedMessage.getUnformattedMessage("pay", "player_not_found");
            if (message != null && !message.isEmpty()) {
                message = message.replace("[target]", targetName);
                ShopRevancedMessage.sendMessage(message, player);
            } else {
                ShopRevancedMessage.sendMessage("&cPlayer not found: " + targetName, player);
            }
            return true;
        }

        // Prevent paying yourself
        if (target.getUniqueId().equals(player.getUniqueId())) {
            sendMessage("pay", "cannot_pay_self", player);
            return true;
        }

        // Check if sender has sufficient funds
        Inventory senderInventory = player.getInventory();
        if (!EconomyUtils.hasSufficientFunds(player, senderInventory, amount)) {
            sendMessage("pay", "insufficient_funds", player);
            return true;
        }

        // Check if receiver can accept the funds
        Inventory targetInventory = target.getPlayer() != null ? target.getPlayer().getInventory() : null;
        if (targetInventory == null && plugin.getCurrencyType() == com.theflood424k.shoprevanced.util.CurrencyType.ITEM) {
            // For item currency, the target must be online to receive items
            sendMessage("pay", "target_must_be_online_for_item_currency", player);
            return true;
        }

        if (targetInventory != null && !EconomyUtils.canAcceptFunds(target, targetInventory, amount)) {
            sendMessage("pay", "target_cannot_receive", player);
            return true;
        }

        // Perform the transaction: deduct from sender, add to receiver
        boolean deducted = EconomyUtils.removeFunds(player, senderInventory, amount);
        if (!deducted) {
            sendMessage("pay", "transaction_failed_deduct", player);
            return true;
        }

        boolean deposited = false;
        if (target.isOnline() && target.getPlayer() != null) {
            deposited = EconomyUtils.addFunds(target, target.getPlayer().getInventory(), amount);
        } else {
            // For offline players with Vault/Experience currency, we can still deposit
            // Item currency requires the player to be online (handled above)
            if (plugin.getCurrencyType() != com.theflood424k.shoprevanced.util.CurrencyType.ITEM) {
                deposited = EconomyUtils.addFunds(target, null, amount);
            }
        }

        if (!deposited) {
            // Rollback sender's funds
            EconomyUtils.addFunds(player, senderInventory, amount);
            sendMessage("pay", "transaction_failed_deposit", player);
            return true;
        }

        // Transaction successful - send messages to both players
        String senderMessage = ShopRevancedMessage.getUnformattedMessage("pay", "sender_success");
        if (senderMessage != null && !senderMessage.isEmpty()) {
            senderMessage = senderMessage.replace("[target]", target.getName())
                    .replace("[amount]", plugin.getPriceString(amount, false));
            ShopRevancedMessage.sendMessage(senderMessage, player);
        } else {
            ShopRevancedMessage.sendMessage("&aYou paid &f" + target.getName() + " &a" + plugin.getPriceString(amount, false) + "&a.", player);
        }

        // Send message to target if online
        if (target.isOnline() && target.getPlayer() != null) {
            String targetMessage = ShopRevancedMessage.getUnformattedMessage("pay", "target_success");
            if (targetMessage != null && !targetMessage.isEmpty()) {
                targetMessage = targetMessage.replace("[sender]", player.getName())
                        .replace("[amount]", plugin.getPriceString(amount, false));
                ShopRevancedMessage.sendMessage(targetMessage, target.getPlayer());
            } else {
                ShopRevancedMessage.sendMessage("&aYou received &f" + plugin.getPriceString(amount, false) + " &afrom &f" + player.getName() + "&a.", target.getPlayer());
            }
        }

        // Log the cross-player transaction
        logTransaction(player, target, amount);

        return true;
    }

    private void sendMessage(String key, String subKey, Player player) {
        String message = ShopRevancedMessage.getUnformattedMessage(key, subKey);
        if (message != null && !message.isEmpty()) {
            ShopRevancedMessage.sendMessage(key, subKey, player, null);
        }
    }

    private void logTransaction(Player sender, OfflinePlayer receiver, double amount) {
        String logMessage = String.format("[Shop] Pay transaction: %s paid %s %s to %s",
                sender.getName(),
                plugin.getPriceString(amount, false),
                plugin.getCurrencyName(),
                receiver.getName());
        plugin.getLogger().helpful(logMessage);
        // Database logging could be added here if needed in the future
    }

    private void sendUsage(Player player) {
        sendMessage("pay", "usage", player);
    }

    private void sendNoPermission(CommandSender sender) {
        String message = ShopRevancedMessage.getUnformattedMessage("pay", "no_permission");
        if (message != null && !message.isEmpty()) {
            if (sender instanceof Player) {
                ShopRevancedMessage.sendMessage(message, (Player) sender);
            } else {
                sender.sendMessage(message);
            }
        } else {
            sender.sendMessage("&cYou do not have permission to use this command.");
        }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) throws IllegalArgumentException {
        List<String> results = new ArrayList<>();
        if (args.length == 1) {
            // Tab complete player names
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p != sender && p.getName().toLowerCase().startsWith(args[0].toLowerCase())) {
                    results.add(p.getName());
                }
            }
        } else if (args.length == 2) {
            // Could suggest common amounts, but for now return empty
        }
        return results;
    }
}
