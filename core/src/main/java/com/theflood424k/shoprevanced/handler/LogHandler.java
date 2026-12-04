package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.util.*;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.ChatColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.sql.*;
import java.util.*;
import java.util.Date;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Handles database logging of ShopRevanced actions and transactions.
 * Supports MySQL, MariaDB, and file-based (H2) storage backends for tracking
 * ShopRevanced purchases, sales, and administrative actions.
 */
public class LogHandler {

    private ShopRevanced plugin;

    private HikariDataSource dataSource;

    private boolean enabled;

    // Connection settings cached from config so conversion source pools can be opened later.
    private DataUpgradeHandler.Backend activeBackendType;
    private String serverName;
    private int port;
    private String databaseName;
    private String username;
    private String password;
    private List<String> connectionProperties;

    /**
     * Creates a new LogHandler and initializes database connection.
     *
     * @param plugin The plugin instance
     * @param shopConfig The ShopRevanced configuration
     */
    public LogHandler(ShopRevanced plugin, YamlConfiguration shopConfig){
        this.plugin = plugin;
        // Setup database connection and check if we should enable database logging
        try {
            startup(shopConfig);
        } catch (Error | Exception e) {
            plugin.getLogger().log(Level.WARNING, "Error initializing database connection. Database logging will not be used. Exception: " + e.getMessage());
            this.enabled = false;
            return;
        }

        if(!enabled)
            return;

        // Force inclusion of the H2 driver class so that it will be compiled into our jar.
        // Without this it just ignores the H2 driver and it gets removed when we minimize our jar!
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException e) {
            e.printStackTrace();
        }

        try {
            testDataSource();
        } catch (SQLException e){
            e.printStackTrace();
            enabled = false;
            plugin.getLogger().log(Level.WARNING, "Error establishing connection to defined database. Logging will not be used.");
            return;
        }

        try {
            initDb();
        } catch (SQLException e){
            e.printStackTrace();
            enabled = false;
            plugin.getLogger().log(Level.WARNING, "Error initializing tables in database. Logging will not be used.");
            return;
        }

        plugin.getLogger().notice("ShopRevanced Database Logging initialized successfully!");
        plugin.getLogger().helpful("Offline Purchase Notifications are Enabled!");
    }

    /**
     * Initializes the database connection based on configuration.
     *
     * @param shopConfig The ShopRevanced configuration containing database settings
     */
    public void startup(YamlConfiguration shopConfig){
        String type = shopConfig.getString("logging.type");
        serverName = shopConfig.getString("logging.serverName");
        databaseName = shopConfig.getString("logging.databaseName");
        port = shopConfig.getInt("logging.port");
        username = shopConfig.getString("logging.user");
        password = shopConfig.getString("logging.password");

        connectionProperties = shopConfig.getStringList("logging.properties");

        // Security: refuse to start remote database logging with an empty/default password.
        if ((type.equalsIgnoreCase("MYSQL") || type.equalsIgnoreCase("MARIADB"))
                && (password == null || password.isEmpty())) {
            plugin.getLogger().log(Level.WARNING,
                    "Database logging is set to '" + type + "' but logging.password is empty in config.yml. "
                            + "Set a strong password before enabling remote database logging.");
            this.enabled = false;
            return;
        }

        if(type.equalsIgnoreCase("OFF")) {
            this.enabled = false;
            return;
        }

        plugin.getLogger().debug("Starting Database (" + type + ") connection to track purchases and ShopRevanced actions!");

        dataSource = createDataSource(type);
        if (dataSource == null) {
            plugin.getLogger().log(Level.WARNING, "Unsupported database type! Please check your `config.yml` file! type: " + type);
            this.enabled = false;
            return;
        }

        this.activeBackendType = DataUpgradeHandler.Backend.parse(type);
        this.enabled = true;
    }

    /**
     * Builds a connection pool for the given backend type from the cached logging settings.
     *
     * @param type the configured backend type (FILE, MYSQL, or MARIADB)
     * @return a new data source, or null when the type is unsupported
     */
    private HikariDataSource createDataSource(String type) {
        if (type.equalsIgnoreCase("MYSQL")) {
            HikariDataSource ds = new HikariDataSource();

            String jdbcURL = "jdbc:mysql://" + serverName + ":" + port + "/" + databaseName;
            boolean first = true;
            for (String property : connectionProperties) {
                if (property == null || !isValidJdbcProperty(property)) {
                    plugin.getLogger().log(Level.WARNING,
                            "Ignoring unsafe logging.properties entry in config.yml: " + property);
                    continue;
                }
                jdbcURL += (first ? "?" : "&") + property;
                first = false;
            }

            ds.setJdbcUrl(jdbcURL);
            ds.setUsername(username);
            ds.setPassword(password);
            ds.setLeakDetectionThreshold(10000);
            ds.setMaximumPoolSize(10);
            ds.setMaxLifetime(600000);
            ds.setPoolName("MYSQL");
            return ds;
        }
        else if (type.equalsIgnoreCase("MARIADB")) {
            HikariConfig config = new HikariConfig();
            config.setDataSourceClassName("org.mariadb.jdbc.MariaDbDataSource");
            config.addDataSourceProperty("serverName", serverName);
            config.addDataSourceProperty("portNumber", port);
            config.addDataSourceProperty("databaseName", databaseName);
            config.addDataSourceProperty("user", username);
            config.addDataSourceProperty("password", password);
            config.setLeakDetectionThreshold(10000);
            config.setMaximumPoolSize(10);
            config.setMaxLifetime(600000);
            config.setPoolName("MARIADB");

            return new HikariDataSource(config);
        }
        else if (type.equalsIgnoreCase("FILE")) {
            try {
                new LegacyH2Migrator(plugin.getLogger()).migrateIfNecessary(
                        plugin.getDataFolder().toPath().resolve("data/" + databaseName), username, password);
            } catch (Exception exception) {
                this.enabled = false;
                plugin.getLogger().log(Level.SEVERE,
                        "The H2 transaction database could not be opened or migrated. Purchase/action database logging "
                                + "and offline purchase notifications are disabled; normal shops remain enabled. The original "
                                + "database was left recoverable. Back up the data directory before retrying.", exception);
                return;
            }

            HikariConfig config = new HikariConfig();
            config.setDriverClassName("org.h2.Driver");
            config.setJdbcUrl(buildFileJdbcUrl());
            config.setUsername(username != null ? username : "sa");
            config.setPassword(password != null ? password : "");
            config.setLeakDetectionThreshold(10000);
            config.setMaximumPoolSize(10);
            config.setMaxLifetime(600000);
            config.setPoolName("FILE");

            return new HikariDataSource(config);
        }
        return null;
    }

    /**
     * Builds the JDBC URL of the embedded H2 log database.
     *
     * @return the FILE backend JDBC URL
     */
    private String buildFileJdbcUrl() {
        return "jdbc:h2:" + plugin.getDataFolder().getAbsolutePath() + "/data/" + databaseName + ";MODE=MySQL";
    }

    /**
     * Closes the database connection.
     */
    public void shutdown() {
        if (dataSource != null) {
            dataSource.close();
        }
    }

    /**
     * Logs a ShopRevanced action (creation or destruction) to the database and console.
     *
     * @param player The player performing the action
     * @param ShopRevanced The ShopRevanced being acted upon
     * @param actionType The type of action performed
     */
    public void logAction(Player player, AbstractShop shop, ShopActionType actionType) {
        if (actionType == ShopActionType.INIT) {
            String chestInfo = (shop.getChestLocation() != null)
                    ? ("x: " + shop.getChestLocation().getBlockX() + " y: " + shop.getChestLocation().getBlockY() + " z: " + shop.getChestLocation().getBlockZ())
                    : "null";
            plugin.getLogger().notice(
                    player.getName() + " created a " + shop.getType().name().toUpperCase() + " ShopRevanced at ("
                            + chestInfo
                            // TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
                            + ") item: " + (shop.getItemStack() != null ? ChatColor.stripColor(PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(shop.getItemStack()))) : "null")
                            // TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
                            + (shop.getSecondaryItemStack() != null ? " barterItem: " + ChatColor.stripColor(PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(shop.getSecondaryItemStack()))) : "")
            );
        }
        if (actionType == ShopActionType.DESTROY) {
            String chestInfo = (shop.getChestLocation() != null)
                    ? ("x: " + shop.getChestLocation().getBlockX() + " y: " + shop.getChestLocation().getBlockY() + " z: " + shop.getChestLocation().getBlockZ())
                    : ((shop.getSignLocation() != null) ? ("x: " + shop.getSignLocation().getBlockX() + " y: " + shop.getSignLocation().getBlockY() + " z: " + shop.getSignLocation().getBlockZ()) : "null");
            plugin.getLogger().notice(
                    player.getName() + " destroyed a " + shop.getType().name().toUpperCase() + " ShopRevanced at ("
                            + chestInfo
                            // TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
                            + ") item: " + (shop.getItemStack() != null ? ChatColor.stripColor(PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(shop.getItemStack()))) : "null")
                            // TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
                            + (shop.getSecondaryItemStack() != null ? " barterItem: " + ChatColor.stripColor(PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(shop.getSecondaryItemStack()))) : "")
            );
        }

        if (!this.enabled) return;
        String worldName = (shop.getSignLocation() != null && shop.getSignLocation().getWorld() != null)
                ? shop.getSignLocation().getWorld().getName() : "null";
        int shopX = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockX() : 0;
        int shopY = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockY() : 0;
        int shopZ = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockZ() : 0;
        String shopOwnerUuid = (shop.getOwnerUUID() != null && shop.getOwnerUUID().equals(plugin.getShopRevancedHandler().getAdminUUID())) ? "admin" : (shop.getOwnerUUID() != null ? shop.getOwnerUUID().toString() : "null");
        String shopUuid = (shop.getId() != null && shop.getId().toString() != null) ? shop.getId().toString() : "";
        String playerUuid = player.getUniqueId().toString();
        String actionTypeStr = actionType.toString();
        final String finalActionTypeStr = actionTypeStr;
        final String finalPlayerUuid = playerUuid;
        final String finalShopOwnerUuid = shopOwnerUuid;
        final String finalShopUuid = shopUuid;
        final String finalWorldName = worldName;
        final int finalShopX = shopX;
        final int finalShopY = shopY;
        final int finalShopZ = shopZ;
        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            // Connect to datasource & create statement in "try" to handle automatically closing the connection!
            try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement("INSERT INTO shop_action(ts, player_uuid, owner_uuid, shop_uuid, player_action, shop_world, shop_x, shop_y, shop_z) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?);");
            ){
                stmt.setTimestamp(1, new Timestamp(new Date().getTime()));
                stmt.setString(2, finalPlayerUuid);
                stmt.setString(3, finalShopOwnerUuid);
                stmt.setString(4, finalShopUuid);
                stmt.setString(5, finalActionTypeStr);
                stmt.setString(6, finalWorldName);
                stmt.setInt(7, finalShopX);
                stmt.setInt(8, finalShopY);
                stmt.setInt(9, finalShopZ);
                stmt.execute();
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "SQL error occurred while trying to log player action.");
                e.printStackTrace();
            }
        });
    }

    /**
     * Logs a ShopRevanced transaction to the database and console, and updates transaction metrics.
     *
     * @param player The player performing the transaction
     * @param ShopRevanced The ShopRevanced involved in the transaction
     * @param transactionType The type of ShopRevanced (BUY, SELL, BARTER)
     * @param price The price of the transaction
     * @param amount The amount of items transacted
     */
    public void logTransaction(Player player, AbstractShop shop, ShopType transactionType, double price, int amount){
        String chestInfoTx = (shop.getChestLocation() != null)
                ? ("x: " + shop.getChestLocation().getBlockX() + " y: " + shop.getChestLocation().getBlockY() + " z: " + shop.getChestLocation().getBlockZ())
                : "null";
        // TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
        String itemNameTx = (shop.getItemStack() != null) ? ChatColor.stripColor(PlainTextComponentSerializer.plainText().serialize(new ItemNameUtil().getName(shop.getItemStack()))) : "null";
        plugin.getLogger().helpful(
            "ShopRevanced " + shop.getType().name().toUpperCase() + " from/to " + player.getName() + ": "
                + itemNameTx + "(x" + amount + ")" + " for " + plugin.getPriceString(price, true)
                + " | ShopRevanced owned by " + shop.getOwnerName() + " at (" + chestInfoTx + ")"
        );

        try {
            boolean isBarterOrItemCurrency = transactionType == ShopType.BARTER || plugin.getCurrencyType() == CurrencyType.ITEM;
            txMetrics.addTransaction(amount, price, isBarterOrItemCurrency);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Error adding transaction to metrics", e);
        }

        if(!enabled) return;
        String worldNameTx = (shop.getSignLocation() != null && shop.getSignLocation().getWorld() != null)
                ? shop.getSignLocation().getWorld().getName() : "null";
        int shopXTx = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockX() : 0;
        int shopYTx = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockY() : 0;
        int shopZTx = (shop.getSignLocation() != null) ? shop.getSignLocation().getBlockZ() : 0;
        String shopOwnerUuidTx = (shop.getOwnerUUID() != null && shop.getOwnerUUID().equals(plugin.getShopRevancedHandler().getAdminUUID())) ? "admin" : (shop.getOwnerUUID() != null ? shop.getOwnerUUID().toString() : "null");
        String shopUuidTx = (shop.getId() != null && shop.getId().toString() != null) ? shop.getId().toString() : "";
        String playerUuidTx = player.getUniqueId().toString();
        String itemBase64 = null;
        String barterItemBase64 = null;
        try {
            if (shop.getItemStack() != null && itemBase64 == null) {
                try {
                    itemBase64 = UtilMethods.itemStackToBase64(shop.getItemStack());
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Error converting itemstack to base64 while trying to log transaction/ShopRevanced action!", e);
                }
            }
            if (shop.getSecondaryItemStack() != null && barterItemBase64 == null) {
                try {
                    barterItemBase64 = UtilMethods.itemStackToBase64(shop.getSecondaryItemStack());
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Error converting itemstack to base64 while trying to log transaction/ShopRevanced action!", e);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Error converting itemstack to base64 while trying to log transaction/ShopRevanced action!", e);
        }
          final String finalItemBase64 = itemBase64;
          final String finalBarterItemBase64 = barterItemBase64;
          final ShopType finalTransactionType = transactionType;
          final double finalPrice = price;
          final int finalAmount = amount;
          final String finalPlayerUuidTx = playerUuidTx;
          final String finalShopOwnerUuidTx = shopOwnerUuidTx;
          final String finalShopUuidTx = shopUuidTx;
          final String finalWorldNameTx = worldNameTx;
          final int finalShopXTx = shopXTx;
          final int finalShopYTx = shopYTx;
          final int finalShopZTx = shopZTx;
        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            // Log the Transaction that occured
            int transactionID = 0;
            // Connect to datasource & create statement in "try" to handle automatically closing the connection!
            try (
                Connection conn = dataSource.getConnection();
                PreparedStatement logTxStmt = conn.prepareStatement("INSERT INTO shop_transaction (t_type, price, amount, item, barter_item) VALUES(?, ?, ?, ?, ?);", Statement.RETURN_GENERATED_KEYS);
            ) {
                logTxStmt.setString(1, finalTransactionType.toString().toUpperCase());
                logTxStmt.setDouble(2, finalPrice);
                logTxStmt.setInt(3, finalAmount);
                logTxStmt.setString(4, finalItemBase64);
                if (finalBarterItemBase64 != null)
                    logTxStmt.setString(5, finalBarterItemBase64);
                else
                    logTxStmt.setNull(5, Types.VARCHAR);
                logTxStmt.setString(4, finalItemBase64);
                if (finalBarterItemBase64 != null)
                    logTxStmt.setString(5, finalBarterItemBase64);
                else
                    logTxStmt.setNull(5, Types.VARCHAR);

                logTxStmt.execute();
                ResultSet txRS = logTxStmt.getGeneratedKeys();
                txRS.next();
                transactionID = txRS.getInt(1);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to log transaction/ShopRevanced action.");
                e.printStackTrace();
            }

            // Log the action that occured
            if (transactionID == 0) return; // Last query failed, so skip this one!
            // Connect to datasource & create statement in "try" to handle automatically closing the connection!
            try (
                Connection conn = dataSource.getConnection();
                PreparedStatement actionStmt = conn.prepareStatement("INSERT INTO shop_action(ts, player_uuid, owner_uuid, shop_uuid, player_action, transaction_id, shop_world, shop_x, shop_y, shop_z) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?);");
            ) {
                actionStmt.setTimestamp(1, new Timestamp(new Date().getTime()));
                actionStmt.setString(2, finalPlayerUuidTx);
                actionStmt.setString(3, finalShopOwnerUuidTx);
                actionStmt.setString(4, finalShopUuidTx);
                actionStmt.setString(5, ShopActionType.TRANSACT.toString());
                actionStmt.setInt(6, transactionID);
                actionStmt.setString(7, finalWorldNameTx);
                actionStmt.setInt(8, finalShopXTx);
                actionStmt.setInt(9, finalShopYTx);
                actionStmt.setInt(10, finalShopZTx);
                actionStmt.execute();
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to log transaction/ShopRevanced action.");
                e.printStackTrace();
            }
        });
    }

    /**
     * Holds the data needed to build a single offline transaction. Collected off the region
     * thread so that Bukkit API (e.g. {@link Bukkit#getWorld(String)}) stays off it on Folia.
     */
    private record PendingTx(String shopWorld, int shopX, int shopY, int shopZ,
                             String tType, double price, String purchaserUUID,
                             int amount, ItemStack itemstack, ItemStack barterItemstack) {
    }

    /**
     * Calculates offline transactions for a player by querying the database.
     *
     * @param offlineTransactions The offline transactions object to populate with calculated data
     */
    public void calculateOfflineTransactions(OfflineTransactions offlineTransactions){
        if(!enabled) {
            offlineTransactions.setIsCalculating(false);
            return;
        }
        offlineTransactions.setIsCalculating(true);

        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            String query = "SELECT * from shop_action RIGHT JOIN shop_transaction on shop_action.transaction_id = shop_transaction.id where owner_uuid=? and ts > ?;";
            // Connect to datasource & create statement in "try" to handle automatically closing the connection!
            try (
                Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(query);
            ) {
                // Initialize variables to accumulate totals
                double totalProfit = 0.0;
                double totalSpent = 0.0;
                Map<ItemStack, Integer> itemsBought = new HashMap<>();
                Map<ItemStack, Integer> itemsSold = new HashMap<>();
                List<PendingTx> pendingTx = new ArrayList<>();

                // Prepare and execute the statement

                stmt.setString(1, offlineTransactions.getPlayerUUID().toString());
                stmt.setTimestamp(2, new Timestamp(offlineTransactions.getLastPlayed()));
                ResultSet resultSet = stmt.executeQuery();

                int size = 0;
                int unreadable = 0;
                if (resultSet != null) {
                    while (resultSet.next()) {
                        // Extract transaction data
                        String purchaserUUID = resultSet.getString("player_uuid");
                        String tType = resultSet.getString("t_type");
                        double price = resultSet.getDouble("price");
                        int amount = resultSet.getInt("amount");
                        String item = resultSet.getString("item");
                        String barterItem = resultSet.getString("barter_item"); // May be null

                        String shopWorld = resultSet.getString("shop_world");
                        int shopX = resultSet.getInt("shop_x");
                        int shopY = resultSet.getInt("shop_y");
                        int shopZ = resultSet.getInt("shop_z");

                        ItemStack itemstack;
                        ItemStack barterItemstack = null;
                        try {
                            itemstack = UtilMethods.itemStackFromBase64(item);
                            if (barterItem != null) {
                                // Barter Item is the "currency" item being spent in the transaction
                                barterItemstack = UtilMethods.itemStackFromBase64(barterItem);
                            }
                        } catch (IOException | ClassNotFoundException | IllegalArgumentException e) {
                            unreadable++;
                            continue;
                        }

                        // Create item stack to use for the Maps (show all identical items as the same sold row)
                        ItemStack itemCheckClone = itemstack.clone();
                        itemCheckClone.setAmount(1);

                        // Process transactions based on their type
                        if (tType.equalsIgnoreCase("BUY")) {
                            // User spent money to buy items
                            totalSpent += price;
                            int itemsBoughtAmt = itemsBought.getOrDefault(itemCheckClone, 0) + amount;
                            itemsBought.put(itemCheckClone,itemsBoughtAmt);
                        } else if (tType.equalsIgnoreCase("SELL")) {
                            // User earned money by selling items
                            totalProfit += price;
                            int itemsSoldAmt = itemsSold.getOrDefault(itemCheckClone, 0) + amount;
                            itemsSold.put(itemCheckClone, itemsSoldAmt);
                        } else if (tType.equalsIgnoreCase("BARTER")) {
                            int itemsAmt = itemsSold.getOrDefault(itemCheckClone, 0) + amount;
                            itemsSold.put(itemCheckClone, itemsAmt);
                            if (barterItemstack != null) {
                                ItemStack barterItemCheckClone = barterItemstack.clone();
                                barterItemCheckClone.setAmount(1);
                                itemsBought.put(barterItemCheckClone, itemsBought.getOrDefault(barterItemCheckClone, 0) + (int) price);
                            }
                        }

                        // Defer Location creation and transaction recording: Bukkit.getWorld() is not
                        // region-safe on Folia, so collect the data off-thread and build Locations
                        // on the main thread below.
                        pendingTx.add(new PendingTx(shopWorld, shopX, shopY, shopZ, tType, price, purchaserUUID, amount, itemstack, barterItemstack));
                        size++;
                    }
                }
                if (unreadable > 0) {
                    final int skipped = unreadable;
                    plugin.getLogger().warning("Skipped " + skipped
                            + " offline transaction(s) with unreadable item data; valid history was preserved.");
                }

                // Create Locations and record transactions on the main thread since Bukkit API is
                // not region-safe on Folia. OfflinePlayer lookups are also moved onto the main thread.
                final int numTransactions = size;
                final double finalTotalProfit = totalProfit;
                final double finalTotalSpent = totalSpent;
                final Map<ItemStack, Integer> finalItemsBought = itemsBought;
                final Map<ItemStack, Integer> finalItemsSold = itemsSold;

                plugin.getFoliaLib().getScheduler().runLater(() -> {
                    for (PendingTx tx : pendingTx) {
                        Location loc = new Location(Bukkit.getWorld(tx.shopWorld()), tx.shopX(), tx.shopY(), tx.shopZ());

                        OfflinePlayer purchaser = null;
                        if (tx.purchaserUUID() != null && !tx.purchaserUUID().isEmpty()) {
                            purchaser = Bukkit.getServer().getOfflinePlayer(UUID.fromString(tx.purchaserUUID()));
                        }

                        offlineTransactions.addTx(loc, ShopType.valueOf(tx.tType()), tx.price(), purchaser, tx.amount(), tx.itemstack(), tx.barterItemstack());
                    }

                    // Update offlineTransactions object with the calculated data
                    offlineTransactions.setNumTransactions(numTransactions);
                    offlineTransactions.setTotalProfit(finalTotalProfit);
                    offlineTransactions.setTotalSpent(finalTotalSpent);
                    offlineTransactions.setItemsBought(finalItemsBought);
                    offlineTransactions.setItemsSold(finalItemsSold);
                    offlineTransactions.setIsCalculating(false);
                }, 0);
            } catch (SQLException e){
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to get offline transactions.");
                e.printStackTrace();
                offlineTransactions.setIsCalculating(false);
            }
        });
    }

    /**
     * Tests the database connection.
     *
     * @throws SQLException If connection test fails
     */
    private void testDataSource() throws SQLException {
        // Connect to datasource & create statement in "try" to handle automatically closing the connection!
        try (Connection conn = dataSource.getConnection()) {
            if (!conn.isValid(1000)) {
                enabled = false;
                plugin.getLogger().log(Level.WARNING, "Could not establish database connection!");
                plugin.getLogger().log(Level.WARNING, "Purchase Database Logging and Offline Purchase notifications are disabled!");
                throw new SQLException("Could not establish database connection.");
            }
            else{
                enabled = true;
                plugin.getLogger().debug("Established connection to database.");
            }
        }
    }

    /**
     * Metrics tracker for recent ShopRevanced transactions.
     */
    private final TransactionMetrics txMetrics = new TransactionMetrics();

    /**
     * Inner class to store metrics for a time bucket.
     */
    private static class TransactionMetrics {
        /**
         * Number of transactions in the current time bucket.
         */
        private int transactionCount = 0;
        /**
         * Total item volume in the current time bucket.
         */
        private int itemVolume = 0;

        /**
         * Adds a transaction to the metrics.
         *
         * @param itemCount The number of items transacted
         * @param price The price of the transaction
         * @param isBarterOrItemCurrency Whether the transaction uses barter or item currency
         */
        public void addTransaction(int itemCount, double price, boolean isBarterOrItemCurrency) {
            transactionCount++;
            itemVolume += itemCount;
            // For barter transactions or when currency is items, count the "price" as item volume too
            if (isBarterOrItemCurrency) {
                itemVolume += (int)price;
            }
        }

        /**
         * Resets the transaction count to zero.
         */
        public void resetTransactionCount() {
            transactionCount = 0;
        }

        /**
         * Resets the item volume to zero.
         */
        public void resetItemVolume() {
            itemVolume = 0;
        }

        /**
         * Gets the current transaction count.
         *
         * @return The number of transactions
         */
        public int getTransactionCount() {
            return transactionCount;
        }

        /**
         * Gets the current item volume.
         *
         * @return The total item volume
         */
        public int getItemVolume() {
            return itemVolume;
        }
    }

    /**
     * Gets the number of transactions during the last 30 minutes.
     *
     * @return The number of recent transactions
     */
    public int getRecentTransactionCount() {
        int count = txMetrics.getTransactionCount();
        txMetrics.resetTransactionCount();
        return count;
    }

    /**
     * Gets the number of items bought and sold during the last 30 minutes.
     *
     * @return The total item volume
     */
    public int getRecentItemVolume() {
        try {
            int volume = txMetrics.getItemVolume();
            txMetrics.resetItemVolume();
            return volume;
        } catch (Exception e) {
            plugin.getLogger().debug("Error calculating recent item volume");
            return 0; // Return 0 if any error occurs
        }
    }

    /**
     * Initializes and upgrades the database schema.
     *
     * <p>The baseline tables come from the {@code dbsetup.sql} resource. {@link DataUpgradeHandler}
     * versions the layout in a {@code shop_schema_version} table and applies migrations on every
     * startup, baselining legacy databases that predate version tracking without touching their
     * existing rows.</p>
     *
     * @throws SQLException If the setup resource cannot be read or a migration fails
     */
    private void initDb() throws SQLException {
        // first lets read our setup file.
        // This file contains statements to create our inital tables.
        // it is located in the resources.
        String setup;
        try (InputStream in = plugin.getResource("dbsetup.sql")) {
            if (in == null) {
                throw new SQLException("Could not find dbsetup.sql resource.");
            }
            setup = new BufferedReader(new InputStreamReader(in)).lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            throw new SQLException("Could not read db setup file.", e);
        }

        int schemaVersion;
        try (Connection conn = dataSource.getConnection()) {
            schemaVersion = DataUpgradeHandler.applyMigrations(conn, setup);
        }
        if (schemaVersion > DataUpgradeHandler.CURRENT_SCHEMA_VERSION) {
            plugin.getLogger().log(Level.WARNING,
                    "Log database schema version " + schemaVersion + " is newer than this version of ShopRevanced"
                            + " supports (version " + DataUpgradeHandler.CURRENT_SCHEMA_VERSION + ")."
                            + " Please update the plugin; database logging may not work correctly until then.");
        }
        plugin.getLogger().debug("Successfully initialized database (schema version " + schemaVersion + ").");
    }

    /**
     * Gets the backend type the handler is currently logging to.
     *
     * @return the active backend, or null when database logging is disabled
     */
    public DataUpgradeHandler.Backend getActiveBackendType() {
        return activeBackendType;
    }

    /**
     * Copies the log history of a previous database backend into the currently active one.
     *
     * <p>The conversion runs asynchronously as pure JDBC work (no region-sensitive Bukkit API), so
     * it is safe on Folia. The callback is invoked exactly once: either with a result and a null
     * error, or with a null result and an error message. On failure the target database is left
     * unchanged.</p>
     *
     * @param sourceType the backend to copy data from (FILE, MYSQL, or MARIADB); must differ from
     *                   the active backend
     * @param callback   invoked with the conversion outcome on completion
     */
    public void convertFrom(String sourceType, BiConsumer<DataUpgradeHandler.ConversionResult, String> callback) {
        String error = DataUpgradeHandler.validateConversion(
                activeBackendType == null ? null : activeBackendType.name(), sourceType);
        if (error != null) {
            callback.accept(null, error);
            return;
        }
        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            HikariDataSource sourceDataSource = null;
            try {
                sourceDataSource = openSourceDataSource(sourceType);
                try (Connection source = sourceDataSource.getConnection();
                     Connection target = dataSource.getConnection()) {
                    DataUpgradeHandler.ConversionResult result = DataUpgradeHandler.convertData(source, target);
                    callback.accept(result, null);
                }
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Error converting log data from " + sourceType + ": " + e.getMessage(), e);
                callback.accept(null, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            } finally {
                if (sourceDataSource != null) {
                    sourceDataSource.close();
                }
            }
        });
    }

    /**
     * Opens a connection pool for a conversion source backend.
     *
     * <p>Remote sources reuse the cached logging connection settings, which point at the same
     * server the plugin is configured for; FILE sources open the embedded H2 log files.</p>
     *
     * @param sourceType the backend to open (FILE, MYSQL, or MARIADB)
     * @return a new data source for the source backend; the caller must close it
     */
    private HikariDataSource openSourceDataSource(String sourceType) {
        if (sourceType.equalsIgnoreCase("FILE")) {
            HikariConfig config = new HikariConfig();
            config.setDriverClassName("org.h2.Driver");
            config.setJdbcUrl(buildFileJdbcUrl());
            config.setUsername(username != null ? username : "sa");
            config.setPassword(password != null ? password : "");
            config.setLeakDetectionThreshold(10000);
            config.setMaximumPoolSize(10);
            config.setMaxLifetime(600000);
            config.setPoolName("CONVERT-SOURCE");
            return new HikariDataSource(config);
        }
        return createDataSource(sourceType);
    }

    /**
     * Reads the current state of the active log database asynchronously.
     *
     * @param callback invoked with the status, or null when logging is disabled or the database
     *                 could not be read
     */
    public void getDataStatus(Consumer<DataUpgradeHandler.DbStatus> callback) {
        if (!enabled || activeBackendType == null) {
            callback.accept(null);
            return;
        }
        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            try (Connection conn = dataSource.getConnection()) {
                callback.accept(DataUpgradeHandler.readStatus(conn, activeBackendType.name()));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Error reading log database status.", e);
                callback.accept(null);
            }
        });
    }

    /**
     * Returns whether the log handler is enabled.
     *
     * @return true if logging is enabled, false otherwise
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Validates a JDBC URL property read from config to prevent URL injection.
     * Only allows a simple `key=value` form where the key is alphanumeric/dot/underscore
     * and the value contains no spaces, semicolons, ampersands, or question marks.
     *
     * @param property the raw property string from config.yml
     * @return true if the property is safe to append to a JDBC URL
     */
    public static boolean isValidJdbcProperty(String property) {
        if (property == null || property.isEmpty()) {
            return false;
        }
        int eq = property.indexOf('=');
        if (eq <= 0 || eq == property.length() - 1) {
            return false;
        }
        String key = property.substring(0, eq);
        String value = property.substring(eq + 1);
        if (!key.matches("[A-Za-z0-9_.]+")) {
            return false;
        }
        return !value.contains(";") && !value.contains("&")
                && !value.contains("?") && !value.contains(" ")
                && !value.contains("\t") && !value.contains("\r")
                && !value.contains("\n");
    }
}







