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
            plugin.getLogger().log(Level.WARNING, "Failed to load the H2 database driver class", e);
        }

        try {
            testDataSource();
        } catch (SQLException e){
            enabled = false;
            plugin.getLogger().log(Level.WARNING, "Error establishing connection to defined database. Logging will not be used.", e);
            return;
        }

        try {
            initDb();
        } catch (SQLException e){
            enabled = false;
            plugin.getLogger().log(Level.WARNING, "Error initializing tables in database. Logging will not be used.", e);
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
        String serverName = shopConfig.getString("logging.serverName");
        String databaseName = shopConfig.getString("logging.databaseName");
        int port = shopConfig.getInt("logging.port");
        String username = shopConfig.getString("logging.user");
        String password = shopConfig.getString("logging.password");

       List<String> connectionProperties = shopConfig.getStringList("logging.properties");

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

        if (type.equalsIgnoreCase("MYSQL")) {
            dataSource = new HikariDataSource();

            String jdbcURL = "jdbc:mysql://"+serverName+":"+port+"/"+databaseName;
            boolean first = true;
            for(String property : connectionProperties){
                if (property == null || !isValidJdbcProperty(property)) {
                    plugin.getLogger().log(Level.WARNING,
                            "Ignoring unsafe logging.properties entry in config.yml: " + property);
                    continue;
                }
                jdbcURL += (first ? "?" : "&") + property;
                first = false;
            }

            dataSource.setJdbcUrl(jdbcURL);
            dataSource.setUsername(username);
            dataSource.setPassword(password);
            dataSource.setLeakDetectionThreshold(10000);
            dataSource.setMaximumPoolSize(10);
            dataSource.setMaxLifetime(600000);
            dataSource.setPoolName("MYSQL");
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

            dataSource = new HikariDataSource(config);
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
            String jdbcURL = "jdbc:h2:" + plugin.getDataFolder().getAbsolutePath() + "/data/" + databaseName + ";MODE=MySQL";
            config.setJdbcUrl(jdbcURL);
            config.setUsername(username != null ? username : "sa");
            config.setPassword(password != null ? password : "");
            config.setLeakDetectionThreshold(10000);
            config.setMaximumPoolSize(10);
            config.setMaxLifetime(600000);
            config.setPoolName("FILE");

            dataSource = new HikariDataSource(config);
        }
        else {
            plugin.getLogger().log(Level.WARNING, "Unsupported database type! Please check your `config.yml` file! type: " + type);
            this.enabled = false;
            return;
        }

        this.enabled = true;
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
                plugin.getLogger().log(Level.WARNING, "SQL error occurred while trying to log player action.", e);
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
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to log transaction/ShopRevanced action.", e);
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
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to log transaction/ShopRevanced action.", e);
            }
        });
    }

    /**
     * Looks up past shop transactions for a given shop owner, optionally filtered by time range,
     * customer name, action type, and result limit. Results are returned newest-first via the
     * supplied callback (invoked on the async database thread).
     *
     * @param ownerUUID The shop owner to look up transactions for (null = all owners)
     * @param startTime Earliest timestamp (epoch ms) to include; 0 = no lower bound
     * @param endTime   Latest timestamp (epoch ms) to include; 0 = no upper bound
     * @param filter    Additional filter criteria (customer name, action type, limit)
     * @param callback  Invoked with the list of matching transaction records
     */
    public void getShopTransactions(UUID ownerUUID, long startTime, long endTime,
                                    TransactionLookupFilter filter,
                                    Consumer<List<PlayerTransactionRecord>> callback) {
        if (!enabled) {
            callback.accept(Collections.emptyList());
            return;
        }

        plugin.getFoliaLib().getScheduler().runAsync(task -> {
            StringBuilder sql = new StringBuilder(
                    "SELECT sa.transaction_id AS action_id, sa.ts, sa.player_uuid, sa.owner_uuid, " +
                            "sa.player_action, sa.transaction_id, " +
                            "st.t_type, st.price, st.amount, st.item, st.barter_item " +
                            "FROM shop_action sa " +
                            "INNER JOIN shop_transaction st ON sa.transaction_id = st.id ");
            List<Object> params = new ArrayList<>();

            boolean hasWhere = false;

            String ownerStr = null;
            if (ownerUUID != null) {
                // Admin shops store the literal "admin" in the owner_uuid column, so the
                // bound value must use the same representation as logAction/logTransaction.
                ownerStr = ownerUUID.equals(plugin.getShopRevancedHandler().getAdminUUID()) ? "admin" : ownerUUID.toString();
                sql.append(hasWhere ? "AND " : "WHERE ");
                sql.append("sa.owner_uuid = ? ");
                params.add(ownerStr);
                hasWhere = true;
            }
            if (startTime > 0) {
                sql.append(hasWhere ? "AND " : "WHERE ");
                sql.append("sa.ts >= ? ");
                params.add(new Timestamp(startTime));
                hasWhere = true;
            }
            if (endTime > 0) {
                sql.append(hasWhere ? "AND " : "WHERE ");
                sql.append("sa.ts <= ? ");
                params.add(new Timestamp(endTime));
                hasWhere = true;
            }

            if (filter != null) {
                String customerName = filter.getCustomerName();
                if (customerName != null && !customerName.isEmpty()) {
                    // The shop_action table stores customer UUIDs, so the name must be
                    // resolved before it can be bound to the query.
                    UUID customerUUID = resolvePlayerUuid(plugin.getServer(), customerName);
                    if (customerUUID == null) {
                        // No player matches the given name, so no rows can match.
                        callback.accept(Collections.emptyList());
                        return;
                    }
                    sql.append(hasWhere ? "AND " : "WHERE ");
                    sql.append("sa.player_uuid = ? ");
                    params.add(customerUUID.toString());
                    hasWhere = true;
                }
                if (filter.getActionType() != null) {
                    sql.append(hasWhere ? "AND " : "WHERE ");
                    sql.append("sa.player_action = ? ");
                    params.add(filter.getActionType().toString());
                    hasWhere = true;
                }
            }

            sql.append("ORDER BY sa.ts DESC ");

            if (filter != null && filter.getLimit() > 0) {
                sql.append("LIMIT ").append(filter.getLimit()).append(" ");
            }

            List<PlayerTransactionRecord> records = new ArrayList<>();
            try {
                try (Connection conn = dataSource.getConnection();
                     PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
                    for (int i = 0; i < params.size(); i++) {
                        Object param = params.get(i);
                        if (param instanceof Integer) {
                            stmt.setInt(i + 1, (Integer) param);
                        } else {
                            stmt.setObject(i + 1, param);
                        }
                    }
                    ResultSet resultSet = stmt.executeQuery();
                    int count = 0;
                    while (resultSet.next()) {
                        count++;
                        String customerName = resultSet.getString("player_uuid");
                        String actionStr = resultSet.getString("player_action");
                        ShopActionType actionType = ShopActionType.TRANSACT;
                        try {
                            actionType = ShopActionType.valueOf(actionStr);
                        } catch (IllegalArgumentException ignored) {
                        }
                        double price = resultSet.getDouble("price");
                        int amount = resultSet.getInt("amount");
                        String itemBase64 = resultSet.getString("item");
                        String barterItemBase64 = resultSet.getString("barter_item");
                        long timestamp = resultSet.getTimestamp("ts").getTime();

                        // Resolve stored UUIDs to display names when the server knows the player.
                        // owner_uuid must be read per row: all-owner queries span multiple owners,
                        // and admin shops store the literal "admin" instead of a UUID.
                        String ownerUuidStr = resultSet.getString("owner_uuid");
                        String resolvedCustomer = resolveDisplayName(customerName);
                        String ownerName = "admin".equals(ownerUuidStr) ? "admin" : resolveDisplayName(ownerUuidStr);

                        records.add(new PlayerTransactionRecord(
                                resultSet.getInt("action_id"),
                                timestamp,
                                resolvedCustomer,
                                ownerName,
                                actionType,
                                price,
                                amount,
                                itemBase64,
                                barterItemBase64
                        ));
                    }
                }
            } catch (Throwable e) {
                plugin.getLogger().log(Level.WARNING, "Error looking up shop transactions.", e);
            }

            callback.accept(records);
        });
    }

    /**
     * Resolves a stored player UUID string to a display name when the player is known
     * to the server. Safe to call from the async database thread: it only reads the
     * server's player data, never region-sensitive state.
     *
     * @param uuidOrName stored UUID string, returned unchanged when it cannot be resolved
     * @return display name for the player, or the raw value when it cannot be resolved
     */
    private String resolveDisplayName(String uuidOrName) {
        if (uuidOrName == null || uuidOrName.isEmpty()) {
            return uuidOrName;
        }
        try {
            org.bukkit.OfflinePlayer offlinePlayer = plugin.getServer().getOfflinePlayer(
                    java.util.UUID.fromString(uuidOrName));
            String name = offlinePlayer.getName();
            if (name != null && !name.isEmpty()) {
                return name;
            }
        } catch (IllegalArgumentException ignored) {
            // Not a valid UUID, keep raw value
        }
        return uuidOrName;
    }

    /**
     * Resolves a player name or UUID string to a UUID. Must be called off the region
     * thread because the offline-player lookup may block while loading player data.
     *
     * @param server     server used for the lookup
     * @param nameOrUuid raw player name or UUID string
     * @return resolved UUID, or null when the name cannot be resolved
     */
    public static UUID resolvePlayerUuid(org.bukkit.Server server, String nameOrUuid) {
        try {
            return UUID.fromString(nameOrUuid);
        } catch (IllegalArgumentException ignored) {
            // Fall through to name lookup
        }
        try {
            org.bukkit.OfflinePlayer offlinePlayer = server.getOfflinePlayer(nameOrUuid);
            if (offlinePlayer != null) {
                return offlinePlayer.getUniqueId();
            }
        } catch (RuntimeException e) {
            Bukkit.getLogger().warning("Failed to resolve player name '" + nameOrUuid + "': " + e.getMessage());
        }
        return null;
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
                plugin.getLogger().log(Level.WARNING,"SQL error occurred while trying to get offline transactions.", e);
                offlineTransactions.setIsCalculating(false);
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING,"IOException occurred while trying to get offline transactions. Unable to parse itemstack from base64!", e);
                offlineTransactions.setIsCalculating(false);
            } catch (ClassNotFoundException e) {
                plugin.getLogger().log(Level.WARNING,"ClassNotFoundException occurred while trying to get offline transactions. Unable to parse itemstack from base64!", e);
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
     * Initializes database tables from setup file.
     *
     * @throws SQLException If database initialization fails
     */
    private void initDb() throws SQLException {
        // first lets read our setup file.
        // This file contains statements to create our inital tables.
        // it is located in the resources.
        String setup;
        try (InputStream in = plugin.getResource("dbsetup.sql")) { //TODO this is throwing an error. cannot access class jdk.xml.internal.SecuritySupport (in module java.xml) because module java.xml does not export jdk.xml.internal to unnamed module
//            setup = new String(in.readAllBytes()); // Java 9+ way
            setup = new BufferedReader(new InputStreamReader(in)).lines().collect(Collectors.joining("\n")); // Legacy way
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING,"Could not read db setup file.", e);
            return;
        }
        // Mariadb can only handle a single query per statement. We need to split at ;.
        String[] queries = setup.split(";");

        // execute each query to the database.
        for (String query : queries) {
            // If you use the legacy way you have to check for empty queries here.
            //if (query.isBlank())) continue;
            if (query.isEmpty()) continue;
            // Connect to datasource & create statement in "try" to handle automatically closing the connection!
            try (
                Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(query);
            ) {
                stmt.execute();
            }
        }
        plugin.getLogger().debug("Successfully initialized database.");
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







