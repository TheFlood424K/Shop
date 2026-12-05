package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.gui.ShopGuiWindow;
import com.theflood424k.shoprevanced.util.CurrencyType;
import com.theflood424k.shoprevanced.util.ItemListType;
import com.theflood424k.shoprevanced.util.PlayerSettings;
import com.theflood424k.shoprevanced.util.ShopRevancedMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.StringUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CommandHandler extends BukkitCommand {

    private ShopRevanced plugin;

    public CommandHandler(ShopRevanced instance, String permission, String name, String description, String usageMessage, List<String> aliases) {
        super(name, description, usageMessage, aliases);
        this.setPermission(permission);
        plugin = instance;
        try {
            register();
        } catch (Exception e){
            e.printStackTrace();
        }
    }

    private void sendCommandMessage(String subType, Player player) {
        ShopRevancedMessage.sendMessage("command", subType, player, null);
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                Player player = (Player) sender;

                if(plugin.useGUI()) {
                    ShopGuiWindow window = plugin.getGuiHandler().getWindow(player);
                    window.open();
                }
                else {
                    //these are commands all players have access to
                    sendCommandMessage("list", player);
                    sendCommandMessage("currency", player);

                    //these are commands only operators have access to
                    if (player.hasPermission("ShopRevanced.operator") || player.isOp()) {
                        sendCommandMessage("setcurrency", player);
                        sendCommandMessage("setgamble", player);
                        sendCommandMessage("itemrefresh", player);
                        if(plugin.getItemListType() != ItemListType.NONE){
                            sendCommandMessage("itemlist", player);
                        }
                        sendCommandMessage("reload", player);
                    }
                }
            }
            //these are commands that can be executed from the console
            else{
                sender.sendMessage("/"+this.getName()+" list - list all shops on server");
                sender.sendMessage("/"+this.getName()+" currency - information about currency being used on server");
                sender.sendMessage("/"+this.getName()+" item refresh - refresh display items on all shops");
                sender.sendMessage("/"+this.getName()+" reload - reload ShopRevanced plugin");
            }
        } else if (args.length == 1) {
            if (args[0].equalsIgnoreCase("list")) {
                if (sender instanceof Player) {
                    Player player = (Player)sender;
                    sendCommandMessage("list_output_total", player);
                    if(plugin.usePerms())
                        sendCommandMessage("list_output_perms", player);
                    else
                        sendCommandMessage("list_output_noperms", player);
                }
                else
                    sender.sendMessage("[ShopRevanced] There are " + plugin.getShopRevancedHandler().getNumberOfShops() + " shops registered on the server.");
            }
            else if (args[0].equalsIgnoreCase("reload")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && !player.isOp())) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    plugin.reload();
                    sendCommandMessage("reload_output", player);
                } else {
                    plugin.reload();
                    sender.sendMessage("[ShopRevanced] Reloaded plugin.");
                }

                for(Player p : Bukkit.getOnlinePlayers()){
                    if(p != null){
                        p.closeInventory();
                    }
                }
                plugin.getShopRevancedHandler().removeLegacyDisplays();

            }
            else if (args[0].equalsIgnoreCase("currency")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && player.hasPermission("ShopRevanced.operator")) || player.isOp()) {

                        sendCommandMessage("currency_output", player);
                        sendCommandMessage("currency_output_tip", player);
                        return true;
                    }
                } else {
                    sender.sendMessage("The server is using "+plugin.getCurrencyName()+" as currency.");
                }
            }
            else if (args[0].equalsIgnoreCase("setcurrency")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && player.hasPermission("ShopRevanced.operator")) || player.isOp()) {
                        if(plugin.getCurrencyType() != CurrencyType.ITEM){
                            sendCommandMessage("error_novault", player);
                            return true;
                        }
                        else{
                            ItemStack handItem = player.getInventory().getItemInMainHand();
                            if(handItem == null || handItem.getType() == Material.AIR){
                                sendCommandMessage("error_nohand", player);
                                return true;
                            }
                            handItem.setAmount(1);
                            plugin.setItemCurrency(handItem);
                            sendCommandMessage("setcurrency_output", player);
                        }
                        return true;
                    }
                } else {
                    sender.sendMessage("The server is using "+PlainTextComponentSerializer.plainText().serialize(plugin.getItemNameUtil().getName(plugin.getItemCurrency()))+" as currency.");
                }
            }
            else if(args[0].equalsIgnoreCase("setgamble")){
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && !player.isOp())) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    if(player.getInventory().getItemInMainHand() != null && player.getInventory().getItemInMainHand().getType() != Material.AIR)
                        plugin.setGambleDisplayItem(player.getInventory().getItemInMainHand());
                    else {
                        sendCommandMessage("error_nohand", player);
                        return true;
                    }
                }
            }
            else if (args[0].equalsIgnoreCase("data")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if (!isAuthorized(player)) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    sendCommandMessage("data", player);
                }
                else {
                    sender.sendMessage("/"+this.getName()+" data status - view the current log database status");
                    sender.sendMessage("/"+this.getName()+" data convert <FILE/MYSQL/MARIADB> - copy log data from another database into the current one");
                }
            }
        } else if (args.length == 2) {
            if (args[0].equalsIgnoreCase("item") && args[1].equalsIgnoreCase("refresh")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && !player.isOp())) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    plugin.getShopRevancedHandler().removeLegacyDisplays();
                    sendCommandMessage("itemrefresh_output", player);
                } else {
                    plugin.getShopRevancedHandler().removeLegacyDisplays();
                    sender.sendMessage("[ShopRevanced] The display items on all of the shops have been refreshed.");
                }
            }
            else if (args[0].equalsIgnoreCase("itemlist")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if ((plugin.usePerms() && !player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && !player.isOp())) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    if(args[1].equalsIgnoreCase("add")){
                        plugin.getShopRevancedHandler().addInventoryToItemList(player.getInventory());
                        sendCommandMessage("itemlist_add", player);
                    }
                    else if(args[1].equalsIgnoreCase("remove")){
                        plugin.getShopRevancedHandler().removeInventoryFromItemList(player.getInventory());
                        sendCommandMessage("itemlist_remove", player);
                    }
                } else {
                    sender.sendMessage("[ShopRevanced] This command can only be run as a player.");
                }
            }
            else if (args[0].equalsIgnoreCase("notify")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if(args[1].equalsIgnoreCase("user")) {
                        toggleOptionAndNotifyPlayer(player, PlayerSettings.Option.NOTIFICATION_SALE_USER);
                    }
                    else if(args[1].equalsIgnoreCase("owner")) {
                        toggleOptionAndNotifyPlayer(player, PlayerSettings.Option.NOTIFICATION_SALE_OWNER);
                    }
                    else if(args[1].equalsIgnoreCase("stock")) {
                        toggleOptionAndNotifyPlayer(player, PlayerSettings.Option.NOTIFICATION_STOCK);
                    }
                } else {
                    sender.sendMessage("[ShopRevanced] This command can only be run as a player.");
                }
            }
            else if (args[0].equalsIgnoreCase("data")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if (!isAuthorized(player)) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                    if(args[1].equalsIgnoreCase("status")) {
                        sendDatabaseStatus(sender);
                    }
                    else if(args[1].equalsIgnoreCase("convert")) {
                        sendCommandMessage("data_convert", player);
                    }
                } else if (args[1].equalsIgnoreCase("status")) {
                    sendDatabaseStatus(sender);
                } else {
                    sender.sendMessage("/"+this.getName()+" data convert <FILE/MYSQL/MARIADB> - copy log data from another database into the current one");
                }
            }
        } else if (args.length == 3) {
            if (args[0].equalsIgnoreCase("data") && args[1].equalsIgnoreCase("convert")) {
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if (!isAuthorized(player)) {
                        sendCommandMessage("not_authorized", player);
                        return true;
                    }
                }
                convertDatabase(sender, args[2]);
            }
        }
        return true;
    }

    private boolean isAuthorized(Player player) {
        return (plugin.usePerms() && player.hasPermission("ShopRevanced.operator")) || (!plugin.usePerms() && player.isOp());
    }

    private void convertDatabase(CommandSender sender, String sourceType) {
        LogHandler logHandler = plugin.getLogHandler();
        if (logHandler == null || !logHandler.isEnabled() || logHandler.getActiveBackendType() == null) {
            sender.sendMessage(Component.text("[ShopRevanced] Database logging is not enabled, so there is nothing to convert into.", NamedTextColor.RED));
            return;
        }
        String targetType = logHandler.getActiveBackendType().name();
        String error = DataUpgradeHandler.validateConversion(targetType, sourceType);
        if (error != null) {
            sender.sendMessage(Component.text("[ShopRevanced] Log data conversion failed: " + error, NamedTextColor.RED));
            return;
        }
        if (sender instanceof Player) {
            sendCommandMessage("data_convert_started", (Player) sender);
        } else {
            sender.sendMessage("[ShopRevanced] Converting log data from " + sourceType + " into the current " + targetType + " log database...");
        }
        logHandler.convertFrom(sourceType, (result, conversionError) -> {
            if (conversionError != null) {
                sendResultFromAsync(sender, Component.text("[ShopRevanced] Log data conversion failed: " + conversionError, NamedTextColor.RED));
                return;
            }
            sendResultFromAsync(sender, Component.text("[ShopRevanced] Log data conversion finished: copied ", NamedTextColor.GREEN)
                    .append(Component.text(String.valueOf(result.transactionsCopied())))
                    .append(Component.text(" transactions and "))
                    .append(Component.text(String.valueOf(result.actionsCopied())))
                    .append(Component.text(" actions.")));
        });
    }

    private void sendDatabaseStatus(CommandSender sender) {
        LogHandler logHandler = plugin.getLogHandler();
        if (logHandler == null || !logHandler.isEnabled() || logHandler.getActiveBackendType() == null) {
            sender.sendMessage(Component.text("[ShopRevanced] Database logging is not enabled.", NamedTextColor.RED));
            return;
        }
        logHandler.getDataStatus(status -> {
            if (status == null) {
                sendResultFromAsync(sender, Component.text("[ShopRevanced] Could not read the log database status. See the server log for details.", NamedTextColor.RED));
                return;
            }
            sendResultFromAsync(sender, Component.text("[ShopRevanced] Log database: ", NamedTextColor.GOLD)
                    .append(Component.text(status.backend(), NamedTextColor.AQUA))
                    .append(Component.text(" | schema version: ", NamedTextColor.GOLD))
                    .append(Component.text(String.valueOf(status.schemaVersion()), NamedTextColor.AQUA)));
            sendResultFromAsync(sender, Component.text("[ShopRevanced] Transactions stored: ", NamedTextColor.GOLD)
                    .append(Component.text(String.valueOf(status.transactions()), NamedTextColor.AQUA)));
            sendResultFromAsync(sender, Component.text("[ShopRevanced] Actions stored: ", NamedTextColor.GOLD)
                    .append(Component.text(String.valueOf(status.actions()), NamedTextColor.AQUA)));
        });
    }

    // Async result callbacks must not message players from an unowned thread; hand off to the owner scheduler like the rest of the plugin.
    private void sendResultFromAsync(CommandSender sender, Component message) {
        if (sender instanceof Player player) {
            plugin.getFoliaLib().getScheduler().runAtEntity(player, task -> player.sendMessage(message));
        } else {
            sender.sendMessage(message);
        }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) throws IllegalArgumentException {
        List<String> results = new ArrayList<>();
        if (args.length == 0) {
            results.add(this.getName());
        }
        else if (args.length == 1) {
            results.add("list");
            results.add("currency");

            boolean showOperatorCommands = false;
            if(sender instanceof Player){
                Player player = (Player)sender;

                if(player.hasPermission("ShopRevanced.operator") || player.isOp()) {
                    showOperatorCommands = true;
                }
            }
            else{
                showOperatorCommands = true;
            }

            if(showOperatorCommands){
                results.add("setcurrency");
                results.add("setgamble");
                results.add("item");
                results.add("notify");
                results.add("data");
                if(ShopRevanced.getPlugin().getItemListType() != ItemListType.NONE){
                    results.add("itemlist");
                }
                results.add("reload");
            }
            return sortedResults(args[0], results);
        }
        else if (args.length == 2) {
            if(args[0].equalsIgnoreCase("notify")){
                results.add("user");
                results.add("owner");
                results.add("stock");
            }

            boolean showOperatorCommands = false;
            if(sender instanceof Player){
                Player player = (Player)sender;

                if(player.hasPermission("ShopRevanced.operator") || player.isOp()) {
                    showOperatorCommands = true;
                }
            }
            else{
                showOperatorCommands = true;
            }

            if(showOperatorCommands){
                if(ShopRevanced.getPlugin().getItemListType() != ItemListType.NONE){
                    if(args[0].equalsIgnoreCase("itemlist")) {
                        results.add("add");
                        results.add("remove");
                    }
                }
                if(args[0].equalsIgnoreCase("item")) {
                    results.add("refresh");
                }
                if(args[0].equalsIgnoreCase("data")) {
                    results.add("status");
                    results.add("convert");
                }
            }
            return sortedResults(args[1], results);
        }
        else if (args.length == 3) {
            boolean showOperatorCommands = false;
            if(sender instanceof Player){
                Player player = (Player)sender;

                if(player.hasPermission("ShopRevanced.operator") || player.isOp()) {
                    showOperatorCommands = true;
                }
            }
            else{
                showOperatorCommands = true;
            }

            if(showOperatorCommands){
                if(args[0].equalsIgnoreCase("data") && args[1].equalsIgnoreCase("convert")) {
                    results.add("FILE");
                    results.add("MYSQL");
                    results.add("MARIADB");
                }
            }
            return sortedResults(args[2], results);
        }
        return results;
    }

    private void toggleOptionAndNotifyPlayer(Player player, PlayerSettings.Option option) {
        ShopRevanced.getPlugin().getGuiHandler().toggleNotificationSetting(player, option);

        switch (option) {
            case NOTIFICATION_SALE_USER:
                sendCommandMessage("notify_user", player);
                break;
            case NOTIFICATION_SALE_OWNER:
                sendCommandMessage("notify_owner", player);
                break;
            case NOTIFICATION_STOCK:
                sendCommandMessage("notify_stock", player);
                break;
        }
    }

    private void register() {
        Bukkit.getCommandMap().register(this.getName(), this);
    }

    // Sorts possible results to provide true tab auto complete based off of what is already typed.
    public List <String> sortedResults(String arg, List<String> results) {
        final List < String > completions = new ArrayList < > ();
        StringUtil.copyPartialMatches(arg, results, completions);
        Collections.sort(completions);
        results.clear();
        for (String s: completions) {
            results.add(s);
        }
        return results;
    }
}



