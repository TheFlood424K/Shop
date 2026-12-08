package com.theflood424k.shoprevanced;

import com.theflood424k.shoprevanced.compat.CompatibilityManager;
import com.theflood424k.shoprevanced.compat.CompatibilityProvider;
import com.theflood424k.shoprevanced.config.ConfigManager;
import com.theflood424k.shoprevanced.config.ConfigValidator;
import com.theflood424k.shoprevanced.debug.DebugBridge;
import com.theflood424k.shoprevanced.display.DisplayTagOption;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.gui.ShopGUIListener;
import com.theflood424k.shoprevanced.handler.*;
import com.theflood424k.shoprevanced.search.ShopSearchService;
import com.theflood424k.shoprevanced.integration.*;
import com.theflood424k.shoprevanced.listener.BucketEmptyListener;
import com.theflood424k.shoprevanced.listener.CreativeSelectionListener;
import com.theflood424k.shoprevanced.listener.DisplayListener;
import com.theflood424k.shoprevanced.listener.MiscListener;
import com.theflood424k.shoprevanced.listener.ShopCreationListener;
import com.theflood424k.shoprevanced.listener.ShopCreationProcessManager;
import com.theflood424k.shoprevanced.listener.ShopProtectionListener;
import com.theflood424k.shoprevanced.listener.ShopRevancedListener;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.util.*;
import com.theflood424k.shoprevanced.util.Metrics.*;
import de.bluecolored.bluemap.api.BlueMapAPI;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import com.tcoded.folialib.FoliaLib;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/**
 * Main plugin class for ShopRevanced, a chest-based shop plugin for Paper, DivineMC,
 * and Folia servers.
 *
 * <p>This class is the integration hub: {@link #onLoad()} loads configuration, and
 * {@link #onEnable()} wires the event listeners, transaction handler, shop persistence,
 * GUI, transaction logging, commands, bStats metrics, and every optional soft integration
 * (WorldGuard, Towny, BlueMap/Dynmap, trust plugins, Geyser) that is detected at runtime
 * and tolerates absence. Parsed configuration values are cached here and exposed to the
 * rest of the plugin through the accessors below.</p>
 *
 * <p>Folia-compatible: scheduled work runs through {@link #getFoliaLib()} region- or
 * entity-owned scheduling instead of the global Bukkit scheduler.</p>
 */
public class ShopRevanced extends JavaPlugin {

    private static ShopRevanced plugin;
    private ShopRevancedLogger logger = new ShopRevancedLogger(this, true);
    private FoliaLib foliaLib;
    private ConfigManager configManager;

    private static final String CONFIG_PATH_WORLD_GUARD_ENABLED = "worldGuard.enabled";

    private ShopRevancedListener shopRevancedListener;
    private DisplayListener displayListener;
    private TransactionHandler transactionHandler;
    private MiscListener miscListener;
    private CreativeSelectionListener creativeSelectionListener;
    private ShopGUIListener guiListener;

    // Split listeners extracted from MiscListener and ShopRevancedListener
    private BucketEmptyListener bucketEmptyListener;
    private ShopCreationProcessManager shopCreationProcessManager;
    private ShopCreationListener shopCreationListener;
    private ShopProtectionListener shopProtectionListener;

    private ShopRevancedHandler shopRevancedHandler;
    private ShopSearchService shopSearchService;
    private ShopRevancedGuiHandler guiHandler;
    private ItemNameUtil itemNameUtil;
    private ShopRevancedCreationUtil shopRevancedCreationUtil;
    private LogHandler logHandler;
    private Metrics metrics;
    private IntegrationManager integrationManager;

    // Config fields delegated to ConfigManager
    private boolean usePerms;
    private boolean checkUpdates;
    private boolean enableGUI;
    private boolean hookTowny;
    private String commandAlias;
    private CurrencyType currencyType;
    private boolean allowFractionalCurrency;
    private boolean offlinePurchaseNotificationsEnabled;
    private volatile ItemStack itemCurrency;
    private volatile UUID itemCurrencyHeadOwner;
    private ItemStack gambleDisplayItem;
    private String currencyName;
    private String currencyFormat;
    private List<Material> enabledContainers;
    private boolean inverseComboShops;
    private double creationCost;
    private double destructionCost;
    private double teleportCost;
    private double teleportCooldown;
    private boolean returnCreationCost;
    private boolean allowPartialSales;
    private ItemListType itemListType;
    private List<String> worldBlackList;
    private Map<ShopClickType, ShopAction> clickTypeActionMap;
    private double displayProcessInterval;
    private double displayMovementThreshold;
    private double maxShopDisplayDistance;
    private int shopSearchRadius;
    private int displayBatchSize;
    private int displayBatchDelay;
    private boolean checkItemDurability;
    private int displayLightLevel;
    private boolean setGlowingItemFrame;
    private int hoursOfflineToRemoveShops;
    private boolean playSounds;
    private boolean playEffects;
    private boolean setGlowingSignText;
    private boolean destroyShopRequiresSneak;
    private boolean allowCreativeSelection;
    private boolean forceDisplayToNoneIfBlocked;
    private boolean allowCreateMethodSign;
    private boolean allowCreateMethodChest;
    private TreeMap<Double, String> priceSuffixes;
    private Double priceSuffixMinimumValue;

    // Integration-enabled flags
    private boolean dynmapEnabled;
    private boolean bluemapEnabled;
    private BluemapHookListener bluemapHookListener;
    private boolean lwcIntegrationEnabled;
    private boolean bentoBoxIntegrationEnabled;
    private boolean advancedRegionMarketIntegrationEnabled;
    private boolean plotSquaredIntegrationEnabled;
    private boolean boltTrustIntegrationEnabled;
    private boolean blockProtTrustIntegrationEnabled;
    private boolean cashierLockTrustIntegrationEnabled;
    private boolean griefPreventionIntegrationEnabled;
    private boolean geyserIntegrationEnabled;

    // Additional config/state fields
    private boolean arclightExists;
    private boolean ignoreItemRepairCost;
    private int shopCreationTimeout;

    // Economy
    private Economy econ;

    // Display
    private DisplayType displayType;
    private DisplayTagOption displayTagOption;
    private DisplayType[] displayCycle;

    /**
     * Returns the singleton plugin instance, or {@code null} before {@link #onEnable()}
     * assigns it.
     *
     * @return the active {@code ShopRevanced} instance
     */
    public static ShopRevanced getPlugin() {
        return plugin;
    }

    public static boolean loggedDisplayDisabledWarning = false;

    // Return the custom ShopRevancedLogger so that we can log at higher levels.
    /**
     * Returns the plugin's {@link ShopRevancedLogger}, which adds configurable log
     * levels, optional color, and notice/helpful output on top of the standard plugin
     * logger.
     *
     * @return the shared ShopRevanced logger
     */
    @Override
    public ShopRevancedLogger getLogger() { return logger; }

    /**
     * Returns the configuration manager created in {@link #onLoad()}, which owns parsing,
     * migration, and validation of the plugin's YAML configuration files.
     *
     * @return the shared {@link ConfigManager}, or {@code null} before loading
     */
    public ConfigManager getConfigManager() { return configManager; }

    /**
     * Creates the {@link ConfigManager} and loads all configuration files before the
     * plugin enables.
     */
    @Override
    public void onLoad(){
        configManager = new ConfigManager(this);
        configManager.loadConfigs();
    }

    /**
     * Enables the plugin. Copies default config files on first run, applies legacy config
     * migrations, fails fast when {@link ConfigValidator} rejects the configuration,
     * instantiates and registers all listeners and commands, sets up the item or
     * VaultUnlocked economy, initializes the {@link IntegrationManager} soft integrations,
     * starts bStats metrics and the repeating display task, and optionally checks for
     * updates.
     *
     * <p>Disables the plugin and returns early when configuration validation or economy
     * setup fails.</p>
     */
    @Override
    public void onEnable() {
        plugin = this;

        // Initialize FoliaLib
        foliaLib = new FoliaLib(this);

        for (CompatibilityProvider provider : CompatibilityManager.detect(getServer())) {
            logger.info("Shop " + provider.id() + " compatibility enabled: " + provider.describe(getServer()));
        }

        File configFile = new File(getDataFolder(), "config.yml");
        if (!configFile.exists()) {
            configFile.getParentFile().mkdirs();
            UtilMethods.copy(getResource("config.yml"), configFile);
        }

        File chatConfigFile = new File(getDataFolder(), "chatConfig.yml");
        if (!chatConfigFile.exists()) {
            chatConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(getResource("chatConfig.yml"), chatConfigFile);
        }

        File signConfigFile = new File(getDataFolder(), "signConfig.yml");
        if (!signConfigFile.exists()) {
            signConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(getResource("signConfig.yml"), signConfigFile);
        }

        File displayConfigFile = new File(getDataFolder(), "displayConfig.yml");
        if (!displayConfigFile.exists()) {
            displayConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(getResource("displayConfig.yml"), displayConfigFile);
        }

        try {
            // Check if we need to update any legacy config values

            // v1.10.0
            // Check if offlinePurchaseNotifications.enabled is a new value
            YamlConfiguration oldConfig = SkullConfigSanitizer.load(configFile).config();
            // One time update if the Offline Purchase Notifications feature is being started up for the very first time
            // Previous default OFF, new default FILE
            if (oldConfig.get("offlinePurchaseNotifications") == null && oldConfig.getString("logging.type").equals("OFF")) {
                logger.info("Config default update: v1.10.0(+) is being run for the first time, setting logging type to FILE from old default OFF");
                oldConfig.set("logging.type", "FILE");
                oldConfig.save(configFile);
            }

            // v1.10.2
            // Migrate old hookWorldGuard to new worldGuard.requireAllowShopFlag structure
            if (oldConfig.get("hookWorldGuard") != null && oldConfig.get("worldGuard.requireAllowShopFlag") == null) {
                boolean oldValue = oldConfig.getBoolean("hookWorldGuard");
                logger.info("Config migration: moving 'hookWorldGuard' to 'worldGuard.requireAllowShopFlag'");
                oldConfig.set("worldGuard.requireAllowShopFlag", oldValue);
                oldConfig.set("hookWorldGuard", null); // remove old key
                oldConfig.save(configFile);
            }

            // Next time we add a migration lets move it to a util class to keep things clean.

            ConfigUpdater.update(plugin, "config.yml", configFile, new ArrayList<>());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Error updating config file: config.yml", e);
        }

        try {
            ConfigUpdater.update(plugin, "chatConfig.yml", chatConfigFile, new ArrayList<>());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Error updating config file: chatConfig.yml", e);
        }

        try {
            ConfigUpdater.update(plugin, "signConfig.yml", signConfigFile, new ArrayList<>());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Error updating config file: signConfig.yml", e);
        }

        try {
            ConfigUpdater.update(plugin, "displayConfig.yml", displayConfigFile, new ArrayList<>());
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Error updating config file: displayConfig.yml", e);
        }

        configManager.reloadConfig();

        // Fail-fast validation of configuration values before integrations/economy setup.
        try {
            /** Fail-fast validation: an invalid config disables the plugin before integrations and economy are set up. */
            new ConfigValidator().validate(configManager, configManager.getEconomy());
        } catch (IllegalStateException e) {
            this.getLogger().severe("Invalid configuration: " + e.getMessage());
            this.getLogger().severe("Plugin disabled: misconfigured config.yml will not reach integration/economy setup.");
            getServer().getPluginManager().disablePlugin(plugin);
            return;
        }

        YamlConfiguration config = configManager.getConfig();
        // Load logger values again in case the log level was changed on a reload
        this.getLogger().setLogLevel(config.getString("logLevel"));
        this.getLogger().enableColor(config.getBoolean("enableLogColor"));

        shopRevancedCreationUtil = new ShopRevancedCreationUtil(this);

        shopRevancedListener = new ShopRevancedListener(this);
        transactionHandler = new TransactionHandler(this);
        miscListener = new MiscListener(this);
        creativeSelectionListener = new CreativeSelectionListener(this);
        displayListener = new DisplayListener(this);
        guiListener = new ShopGUIListener(this);

        // New split listeners
        shopCreationProcessManager = new ShopCreationProcessManager(this);
        bucketEmptyListener = new BucketEmptyListener(this);
        shopCreationListener = new ShopCreationListener(this, shopCreationProcessManager);
        shopProtectionListener = new ShopProtectionListener(this, shopCreationProcessManager);

        // Load ShopRevancedMessage by initializing it once
        /** Initializes the {@code ShopRevancedMessage} message/formatting model before listeners and handlers are wired. */
        new ShopRevancedMessage(this);
        itemNameUtil = new ItemNameUtil();

        File fileDirectory = new File(this.getDataFolder(), "Data");
        if (!fileDirectory.exists()) {
            boolean success;
            success = (fileDirectory.mkdirs());
            if (!success) {
                this.getLogger().severe("[ShopRevanced] Data folder could not be created!");
            }
        }

        usePerms = configManager.usePerms();
        if (usePerms) {
            this.getLogger().info("Permissions enabled, ShopRevanced will respect player permissions");
        } else {
            this.getLogger().info("Permissions disabled, everyone will be able to create/use shops by default");
        }
        checkUpdates = configManager.checkUpdates();
        enableGUI = configManager.useGUI();
        
        hookTowny = configManager.hookTowny();
        bluemapEnabled = config.getBoolean("bluemap-marker.enabled", false);
        dynmapEnabled = config.getBoolean("dynmap-marker.enabled", false);
        commandAlias = configManager.getCommandAlias();

        // Initialize IntegrationManager with config-detected flags
        integrationManager = new IntegrationManager(this);
        integrationManager.setWorldGuardExists(configManager.worldGuardExists());
        integrationManager.setWorldGuardConfig(configManager.getWorldGuardConfig());
        integrationManager.setLwcIntegrationEnabled(configManager.isLwcIntegrationEnabled());
        integrationManager.setBentoBoxIntegrationEnabled(configManager.isBentoBoxIntegrationEnabled());
        integrationManager.setAdvancedRegionMarketIntegrationEnabled(configManager.isAdvancedRegionMarketIntegrationEnabled());
        integrationManager.setPlotSquaredIntegrationEnabled(configManager.isPlotSquaredIntegrationEnabled());
        integrationManager.setBoltTrustIntegrationEnabled(configManager.isBoltTrustIntegrationEnabled());
        integrationManager.setBlockProtTrustIntegrationEnabled(configManager.isBlockProtTrustIntegrationEnabled());
        integrationManager.setCashierLockTrustIntegrationEnabled(configManager.isCashierLockTrustIntegrationEnabled());
        integrationManager.setGriefPreventionIntegrationEnabled(configManager.isGriefPreventionIntegrationEnabled());
        integrationManager.setGeyserIntegrationEnabled(configManager.isGeyserIntegrationEnabled());
        integrationManager.setHookTowny(hookTowny);
        integrationManager.setBluemapEnabled(bluemapEnabled);
        integrationManager.setDynmapEnabled(dynmapEnabled);

        // Sync integration-enabled flags to local fields for test compatibility
        lwcIntegrationEnabled = configManager.isLwcIntegrationEnabled();
        bentoBoxIntegrationEnabled = configManager.isBentoBoxIntegrationEnabled();
        advancedRegionMarketIntegrationEnabled = configManager.isAdvancedRegionMarketIntegrationEnabled();
        plotSquaredIntegrationEnabled = configManager.isPlotSquaredIntegrationEnabled();
        boltTrustIntegrationEnabled = configManager.isBoltTrustIntegrationEnabled();
        blockProtTrustIntegrationEnabled = configManager.isBlockProtTrustIntegrationEnabled();
        cashierLockTrustIntegrationEnabled = configManager.isCashierLockTrustIntegrationEnabled();
        griefPreventionIntegrationEnabled = configManager.isGriefPreventionIntegrationEnabled();
        geyserIntegrationEnabled = configManager.isGeyserIntegrationEnabled();
        currencyType = configManager.getCurrencyType();
        allowFractionalCurrency = configManager.getAllowFractionalCurrency();
        offlinePurchaseNotificationsEnabled = config.getBoolean("offlinePurchaseNotifications.enabled");
        if (offlinePurchaseNotificationsEnabled && config.getString("logging.type").toUpperCase().equals("OFF")) {
            this.getLogger().warning("Offline purchase notifications are enabled in `config.yml` but DB logging is set to `OFF`. Offline purchase notifications will be disabled.");
            this.getLogger().warning("Please set `logging.type` to `FILE` or setup a database in `config.yml` to enable offline purchase notifications.");
            offlinePurchaseNotificationsEnabled = false;
        }
        itemCurrency = configManager.getItemCurrency();
        itemCurrencyHeadOwner = configManager.getItemCurrencyHeadOwner();
        gambleDisplayItem = configManager.getGambleDisplayItem();
        currencyName = configManager.getCurrencyName();
        currencyFormat = configManager.getCurrencyFormat();
        enabledContainers = new ArrayList<>();
        for(String materialString : config.getStringList("enabledContainers")){
            try{
                enabledContainers.add(Material.valueOf(materialString));
            } catch(IllegalArgumentException e) {}
        }
        inverseComboShops = config.getBoolean("inverseComboShops");
        creationCost = configManager.getCreationCost();
        destructionCost = configManager.getDestructionCost();
        teleportCost = configManager.getTeleportCost();
        teleportCooldown = configManager.getTeleportCooldown();
        returnCreationCost = config.getBoolean("returnCreationCost");
        allowPartialSales = configManager.getAllowPartialSales();
        try {
            itemListType = ItemListType.valueOf(config.getString("itemList"));
        } catch(Exception e){
            itemListType = ItemListType.NONE;
        }
        worldBlackList = new ArrayList<>();
        for(String world : config.getStringList("worldBlacklist")){
            worldBlackList.add(world);
        }
        clickTypeActionMap = new HashMap<>();
        clickTypeActionMap.put(ShopClickType.valueOf(config.getString("actionMappings.transactWithShop")), ShopAction.TRANSACT);
        clickTypeActionMap.put(ShopClickType.valueOf(config.getString("actionMappings.transactWithShopFullStack")), ShopAction.TRANSACT_FULLSTACK);
        clickTypeActionMap.put(ShopClickType.valueOf(config.getString("actionMappings.viewShopDetails")), ShopAction.VIEW_DETAILS);
        clickTypeActionMap.put(ShopClickType.valueOf(config.getString("actionMappings.cycleShopDisplay")), ShopAction.CYCLE_DISPLAY);
        displayProcessInterval = configManager.getDisplayProcessInterval();
        displayMovementThreshold = configManager.getDisplayMovementThreshold();
        maxShopDisplayDistance = configManager.getMaxShopDisplayDistance();
        shopSearchRadius = configManager.getShopSearchRadius();
        displayBatchSize = configManager.getDisplayBatchSize();
        displayBatchDelay = configManager.getDisplayBatchDelay();
        // Developer `debug` tools live behind the debug seam: production keeps defaults,
        // the Shop-Debug jar contributes its implementation.
        DebugBridge.initialize(this);
        checkItemDurability = configManager.checkItemDurability();
        displayLightLevel = configManager.getDisplayLightLevel();
        setGlowingItemFrame = configManager.getGlowingItemFrame();
        hoursOfflineToRemoveShops = configManager.getHoursOfflineToRemoveShops();
        playSounds = config.getBoolean("playSounds");
        playEffects = config.getBoolean("playEffects");
        setGlowingSignText = configManager.getGlowingSignText();
        destroyShopRequiresSneak = configManager.getDestroyShopRequiresSneak();
        priceSuffixes = new TreeMap<>();
        priceSuffixMinimumValue = configManager.getPriceSuffixMinimumValue();
        for(String suffixKey : config.getConfigurationSection("priceSuffixes").getKeys(false)){
            if(suffixKey.equals("minimumValue")){
                priceSuffixMinimumValue = configManager.getPriceSuffixMinimumValue();
            }
            else {
                boolean enabled = config.getBoolean("priceSuffixes." + suffixKey + ".enabled");
                if (enabled) {
                    Double suffixValue = config.getDouble("priceSuffixes." + suffixKey + ".value");
                    priceSuffixes.put(suffixValue, suffixKey);
                }
            }
        }
        allowCreativeSelection = config.getBoolean("allowCreativeSelection");
        forceDisplayToNoneIfBlocked = config.getBoolean("forceDisplayToNoneIfBlocked");
        allowCreateMethodSign = configManager.getAllowCreationMethodSign();
        allowCreateMethodChest = configManager.getAllowCreationMethodChest();
        ignoreItemRepairCost = configManager.ignoreItemRepairCost();
        shopCreationTimeout = configManager.getShopCreationTimeout();

        // Check if we should load VAULT economy
        if (configManager.getCurrencyType() == CurrencyType.VAULT) {
            if (configManager.setupEconomy()) {
                var providerName = getServer().getPluginManager().getPlugin("VaultUnlocked") != null ? "VaultUnlocked" : "Vault";
                this.getLogger().info("Shops will use the " + providerName + " economy (" + configManager.getCurrencyName() + ") as currency on the server.");
            } else {
                this.getLogger().severe("Unable to connect to Vault Economy! Are both Vault AND an Economy plugin installed?");
                this.getLogger().severe("Plugin Disabled: Invalid configuration value `currency.type` in config.yml. If you do not wish to use Vault with ShopRevanced, set `currency.type` to `ITEM`.");
                getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
        } else {
            if (configManager.getItemCurrency() == null) {
                this.getLogger().severe("Plugin Disabled: Invalid value for `itemCurrencyID` in `config.yml`");
                getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
            this.getLogger().info("Shops will use " + PlainTextComponentSerializer.plainText().serialize(itemNameUtil.getName(configManager.getItemCurrency())) + "(s) as the currency on the server.");
        }

        // Load CommandHandler by initializing it once
        /** Registers the base {@code /ShopRevanced} command together with its configured alias. */
        new CommandHandler(this, null, commandAlias, "Base command for the ShopRevanced plugin", "/ShopRevanced", new ArrayList(Arrays.asList(commandAlias)));

        // Load TransactionCommandHandler for transaction lookup
        /** Registers the transaction lookup command used to inspect transaction diagnostics. */
        new TransactionCommandHandler(this);

        guiHandler = new ShopRevancedGuiHandler(plugin);
        shopRevancedHandler = new ShopRevancedHandler(plugin);
        shopSearchService = new ShopSearchService(this);
        guiHandler.loadIconsAndTitles();
        logHandler = new LogHandler(plugin, config);

        getServer().getPluginManager().registerEvents(displayListener, this);
        getServer().getPluginManager().registerEvents(shopRevancedListener, this);
        getServer().getPluginManager().registerEvents(shopCreationListener, this);
        getServer().getPluginManager().registerEvents(creativeSelectionListener, this);
        getServer().getPluginManager().registerEvents(guiListener, this);

        // Register new split listeners
        getServer().getPluginManager().registerEvents(bucketEmptyListener, this);
        getServer().getPluginManager().registerEvents(shopProtectionListener, this);

        // Initialize all optional plugin integrations via IntegrationManager
        integrationManager.initialize();

        int bstatsPluginId = 35542;
        metrics = new Metrics(plugin, bstatsPluginId);
        metrics.addCustomChart(new SingleLineChart("transactions", () -> logHandler.getRecentTransactionCount()));
        metrics.addCustomChart(new SingleLineChart("item_volume", () -> logHandler.getRecentItemVolume()));
        metrics.addCustomChart(new SingleLineChart("shops", () -> shopRevancedHandler.getNumberOfShops()));
        metrics.addCustomChart(new AdvancedPie("shop_types", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Buy", shopRevancedHandler.getNumberOfShops(ShopType.BUY));
            valueMap.put("Sell", shopRevancedHandler.getNumberOfShops(ShopType.SELL));
            valueMap.put("Barter", shopRevancedHandler.getNumberOfShops(ShopType.BARTER));
            valueMap.put("Combo", shopRevancedHandler.getNumberOfShops(ShopType.COMBO));
            valueMap.put("Gamble", shopRevancedHandler.getNumberOfShops(ShopType.GAMBLE));
            return valueMap;
        }));
        metrics.addCustomChart(new AdvancedPie("shop_display_types", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Floating Item", shopRevancedHandler.getNumberOfShopDisplayTypes(DisplayType.ITEM));
            valueMap.put("Large Item", shopRevancedHandler.getNumberOfShopDisplayTypes(DisplayType.LARGE_ITEM));
            valueMap.put("Item Frame", shopRevancedHandler.getNumberOfShopDisplayTypes(DisplayType.ITEM_FRAME));
            valueMap.put("Glass Case", shopRevancedHandler.getNumberOfShopDisplayTypes(DisplayType.GLASS_CASE));
            valueMap.put("None", shopRevancedHandler.getNumberOfShopDisplayTypes(DisplayType.NONE));
            return valueMap;
        }));
        metrics.addCustomChart(new AdvancedPie("shop_containers", () -> shopRevancedHandler.getShopContainerCounts()));
        metrics.addCustomChart(new SimplePie("economy_type", () -> { return currencyType.toString(); }));
        metrics.addCustomChart(new SimplePie("fractional_currency", () -> { return String.valueOf(allowFractionalCurrency); }));
        // Add metrics for more configuration options
        metrics.addCustomChart(new SimplePie("use_permissions", () -> String.valueOf(usePerms)));
        metrics.addCustomChart(new SimplePie("allow_partial_sales", () -> String.valueOf(allowPartialSales)));

        // Group these into an advanced pie
        metrics.addCustomChart(new AdvancedPie("shop_creation_methods", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Sign Creation", allowCreateMethodSign ? 1 : 0);
            valueMap.put("Chest Creation", allowCreateMethodChest ? 1 : 0);
            valueMap.put("Signs Disabled", allowCreateMethodSign ? 0 : 1);
            valueMap.put("Chests Disabled", allowCreateMethodChest ? 0 : 1);
            return valueMap;
        }));

        metrics.addCustomChart(new SimplePie("offline_purchase_notifications", () -> String.valueOf(offlinePurchaseNotificationsEnabled)));
        metrics.addCustomChart(new SimplePie("shop_gui_enabled", () -> { return String.valueOf(enableGUI); }));
        metrics.addCustomChart(new SimplePie("allow_searching_items", () -> String.valueOf(allowCreativeSelection)));
        metrics.addCustomChart(new SimplePie("check_item_durability", () -> String.valueOf(checkItemDurability)));
        metrics.addCustomChart(new SimplePie("ignore_item_repair_cost", () -> String.valueOf(ignoreItemRepairCost)));
        metrics.addCustomChart(new AdvancedPie("sounds_and_effects", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Sounds Enabled", playSounds ? 1 : 0);
            valueMap.put("Effects Enabled", playEffects ? 1 : 0);
            valueMap.put("Sounds Disabled", playSounds ? 0 : 1);
            valueMap.put("Effects Disabled", playEffects ? 0 : 1);
            return valueMap;
        }));
        
        metrics.addCustomChart(new SimplePie("worldguard_enabled", () -> { return String.valueOf(worldGuardExists()); }));
        metrics.addCustomChart(new SimplePie("towny_enabled", () -> { return String.valueOf(hookTowny); }));
        metrics.addCustomChart(new SimplePie("dynmap_enabled", () -> String.valueOf(dynmapEnabled)));
        metrics.addCustomChart(new SimplePie("bluemap_enabled", () -> String.valueOf(bluemapEnabled)));
        metrics.addCustomChart(new SimplePie("database_type", () -> String.valueOf(config.getString("logging.type"))));
        
        // Track display type preferences
        metrics.addCustomChart(new SimplePie("item_hover_display_type", () -> displayType.toString()));
        metrics.addCustomChart(new SimplePie("hover_text_activation_type", () -> displayTagOption.toString()));
        
        // Track if ShopRevanced auto-deletion is enabled
        metrics.addCustomChart(new SimplePie("auto_cleanup_dead_shops", () -> String.valueOf(hoursOfflineToRemoveShops > 0)));
        // Track if destroying shops requires sneaking
        metrics.addCustomChart(new SimplePie("destroy_requires_sneak", () -> String.valueOf(destroyShopRequiresSneak)));
        // Track if combo shops are inverted
        metrics.addCustomChart(new SimplePie("inverse_combo_shops", () -> String.valueOf(inverseComboShops)));

        // Add container types tracking - group by container categories
        metrics.addCustomChart(new AdvancedPie("enabled_containers", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            // Track basic chest types
            boolean hasChests = enabledContainers.contains(Material.CHEST) || 
                                enabledContainers.contains(Material.TRAPPED_CHEST);
            valueMap.put("Chests Allowed", hasChests ? 1 : 0);
            valueMap.put("Chests Disabled", hasChests ? 0 : 1);
            
            // Track barrels
            boolean hasBarrel = enabledContainers.contains(Material.BARREL);
            valueMap.put("Barrels Allowed", hasBarrel ? 1 : 0);
            valueMap.put("Barrels Disabled", hasBarrel ? 0 : 1);
            
            // Track if any shulker box is enabled
            boolean hasShulker = enabledContainers.stream()
                    .anyMatch(m -> m.name().endsWith("SHULKER_BOX"));
            valueMap.put("Shulker Boxes Allowed", hasShulker ? 1 : 0);
            valueMap.put("Shulker Boxes Disabled", hasShulker ? 0 : 1);
            
            return valueMap;
        }));
        
        // Track economic barriers (costs)
        metrics.addCustomChart(new AdvancedPie("economic_barriers", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Creation Cost", creationCost > 0 ? 1 : 0);
            valueMap.put("No Creation Cost", creationCost > 0 ? 0 : 1);
            valueMap.put("Destruction Cost", destructionCost > 0 ? 1 : 0);
            valueMap.put("No Destruction Cost", destructionCost > 0 ? 0 : 1);
            valueMap.put("Teleport Cost", teleportCost > 0 ? 1 : 0);
            valueMap.put("No Teleport Cost", teleportCost > 0 ? 0 : 1);
            valueMap.put("Return Creation Cost", returnCreationCost ? 1 : 0);
            valueMap.put("Do not Return Creation Cost", returnCreationCost ? 0 : 1);
            return valueMap;
        }));
        
        // Track display enhancement features (1.17+)
        metrics.addCustomChart(new AdvancedPie("display_enhancements", () -> {
            Map<String, Integer> valueMap = new HashMap<>();
            valueMap.put("Custom Light Level", displayLightLevel > 0 ? 1 : 0);
            valueMap.put("Normal Light Level", displayLightLevel > 0 ? 0 : 1);
            valueMap.put("Glowing Item Frames", setGlowingItemFrame ? 1 : 0);
            valueMap.put("Normal Item Frames", setGlowingItemFrame ? 0 : 1);
            valueMap.put("Glowing Sign Text", setGlowingSignText ? 1 : 0);
            valueMap.put("Normal Sign Text", setGlowingSignText ? 0 : 1);
            return valueMap;
        }));
        
        // Track which click types are used for each action
        // Find which click type is assigned to TRANSACT
        metrics.addCustomChart(new SimplePie("transaction_action_mapping", () -> {
            for (Map.Entry<ShopClickType, ShopAction> entry : clickTypeActionMap.entrySet()) {
                if (entry.getValue() == ShopAction.TRANSACT) return entry.getKey().toString();
            }
            return "NOT_SET";
        }));
        // Find which click type is assigned to TRANSACT_FULLSTACK
        metrics.addCustomChart(new SimplePie("full_stack_transaction_action_mapping", () -> {
            for (Map.Entry<ShopClickType, ShopAction> entry : clickTypeActionMap.entrySet()) {
                if (entry.getValue() == ShopAction.TRANSACT_FULLSTACK) return entry.getKey().toString();
            }
            return "NOT_SET";
        }));
        // Find which click type is assigned to VIEW_DETAILS
        metrics.addCustomChart(new SimplePie("view_details_action_mapping", () -> {
            for (Map.Entry<ShopClickType, ShopAction> entry : clickTypeActionMap.entrySet()) {
                if (entry.getValue() == ShopAction.VIEW_DETAILS) return entry.getKey().toString();
            }
            return "NOT_SET";
        }));
        // Find which click type is assigned to CYCLE_DISPLAY
        metrics.addCustomChart(new SimplePie("cycle_display_action_mapping", () -> {
            for (Map.Entry<ShopClickType, ShopAction> entry : clickTypeActionMap.entrySet()) {
                if (entry.getValue() == ShopAction.CYCLE_DISPLAY) return entry.getKey().toString();
            }
            return "NOT_SET";
        }));

        metrics.addCustomChart(new SimplePie("display_processing_interval", () -> String.valueOf(displayProcessInterval)));
        metrics.addCustomChart(new SimplePie("display_movement_threshold", () -> String.valueOf(displayMovementThreshold)));
        metrics.addCustomChart(new SimplePie("display_max_shop_distance", () -> String.valueOf(maxShopDisplayDistance)));
        metrics.addCustomChart(new SimplePie("display_shop_search_radius", () -> String.valueOf(shopSearchRadius)));
        metrics.addCustomChart(new SimplePie("display_batch_size", () -> String.valueOf(displayBatchSize)));
        metrics.addCustomChart(new SimplePie("display_batch_delay", () -> String.valueOf(displayBatchDelay)));

        displayListener.startRepeatingDisplayViewTask();

        this.getLogger().info("Enabled ShopRevanced " + this.getDescription().getVersion());

        if(checkUpdates){
            /** Notifies the console when a newer plugin release is available. */
            new UpdateChecker(this).checkForUpdate();
        }
    }

    /**
     * Disables the plugin: cancels all FoliaLib scheduled tasks, saves all shops and the
     * player name cache, and shuts down transaction logging, bStats metrics, and every
     * optional integration.
     */
    @Override
    public void onDisable(){
        // Cancel all FoliaLib scheduled tasks
        if (foliaLib != null) {
            foliaLib.getScheduler().cancelAllTasks();
        }
        
        //save any remaining shops (usually not required but just in case)
        if (shopRevancedHandler != null) shopRevancedHandler.saveAllShops();

        // Save player name cache to ensure no data loss
        PlayerNameCache.saveToFile();

        // shutdown the database
        if (logHandler != null) logHandler.shutdown();
        if (metrics != null) metrics.shutdown();

        // Shutdown all integrations
        if (integrationManager != null) integrationManager.shutdown();

        this.getLogger().info("Disabled ShopRevanced " + this.getDescription().getVersion());
    }

    /**
     * Reloads the plugin by unregistering all event listeners, removing every shop
     * display, and running a full {@link #onDisable()} / {@link #onEnable()} cycle so
     * configuration changes take effect.
     */
    public void reload(){
        this.getLogger().info("Reloading ShopRevanced " + this.getDescription().getVersion());

        HandlerList.unregisterAll(displayListener);
        HandlerList.unregisterAll(shopRevancedListener);
        HandlerList.unregisterAll(miscListener);
        HandlerList.unregisterAll(creativeSelectionListener);
        HandlerList.unregisterAll(guiListener);

        // Unregister new split listeners
        HandlerList.unregisterAll(bucketEmptyListener);
        HandlerList.unregisterAll(shopCreationListener);
        HandlerList.unregisterAll(shopProtectionListener);

        plugin.getShopRevancedHandler().removeAllDisplays(null);

        onDisable();
        onEnable();
    }

    /**
     * Hooks the VaultUnlocked economy by resolving its registered {@link Economy} service
     * provider and caching it for {@link #getEconomy()}.
     *
     * @return {@code true} when VaultUnlocked is installed and an economy provider was
     *         resolved
     */
    private boolean setupEconomy() {
        boolean connected = configManager.setupEconomy();
        econ = connected ? configManager.getEconomy() : null;
        return connected;
    }

    /**
     * Returns the core shop interaction listener handling shop opening, transactions,
     * teleports, explosions, and offline-transaction tracking.
     *
     * @return the registered {@link ShopRevancedListener}
     */
    public ShopRevancedListener getShopRevancedListener() {
        return shopRevancedListener;
    }

    /**
     * Returns the display listener that maintains shop display entities and streams them
     * to nearby players, including the repeating processing task started in
     * {@link #onEnable()}.
     *
     * @return the registered {@link DisplayListener}
     */
    public DisplayListener getDisplayListener() {
        return displayListener;
    }

    /**
     * Returns the misc listener covering remaining shop world events such as bucket
     * emptying near shops, breaking blocks under shops, and shop container expansion.
     *
     * @return the registered {@link MiscListener}
     */
    public MiscListener getMiscListener(){
        return miscListener;
    }

    /**
     * Returns the creative selection listener that lets creative players pick an item
     * from the hotbar as the shop item when {@link #allowCreativeSelection()} is enabled,
     * and guards that selection against mode, inventory, and movement changes.
     *
     * @return the registered {@link CreativeSelectionListener}
     */
    public CreativeSelectionListener getCreativeSelectionListener() {
        return creativeSelectionListener;
    }

    /**
     * Returns the split-out listener that cancels bucket emptying onto shop signs,
     * containers, and display items.
     *
     * @return the registered {@link BucketEmptyListener}
     */
    public BucketEmptyListener getBucketEmptyListener() {
        return bucketEmptyListener;
    }

    /**
     * Returns the thread-safe manager tracking each player's in-progress shop creation
     * process until it completes or expires.
     *
     * @return the shared {@link ShopCreationProcessManager}
     */
    public ShopCreationProcessManager getShopCreationProcessManager() {
        return shopCreationProcessManager;
    }

    /**
     * Returns the listener that starts sign-based and chat-based shop creation flows and
     * hands them to {@link #getShopCreationProcessManager()}.
     *
     * @return the registered {@link ShopCreationListener}
     */
    public ShopCreationListener getShopCreationListener() {
        return shopCreationListener;
    }

    /**
     * Returns the listener that protects existing shops from breakage of the shop block,
     * the block underneath it, and unwanted expansion.
     *
     * @return the registered {@link ShopProtectionListener}
     */
    public ShopProtectionListener getShopProtectionListener() {
        return shopProtectionListener;
    }

    /**
     * Returns the BlueMap hook listener that keeps shop POI markers in sync with
     * BlueMap, delegating to the {@link IntegrationManager}.
     *
     * @return the {@link BluemapHookListener}, or {@code null} before integrations are
     *         initialized or when BlueMap is absent
     */
    public BluemapHookListener getBluemapHookListener() {
        return integrationManager != null ? integrationManager.getBluemapHookListener() : null;
    }

    /**
     * Returns the {@link TransactionHandler} that executes shop transactions from click
     * events, despite the legacy "helper" name.
     *
     * @return the shared transaction handler
     */
    public TransactionHandler getTransactionHelper() {
        return transactionHandler;
    }

    /**
     * Returns the shop handler that owns shop lookup, persistence, and display
     * bookkeeping for every loaded shop.
     *
     * @return the shared {@link ShopRevancedHandler}
     */
    public ShopRevancedHandler getShopRevancedHandler() {
        return shopRevancedHandler;
    }

    /**
     * Returns the search service that filters loaded shops by item and other criteria
     * for GUI and command queries.
     *
     * @return the shared {@link ShopSearchService}
     */
    public ShopSearchService getShopSearchService() {
        return shopSearchService;
    }

    /**
     * Returns the GUI handler that builds and serves shop inventory menus, including
     * icons, titles, and teleport actions.
     *
     * @return the shared {@link ShopRevancedGuiHandler}
     */
    public ShopRevancedGuiHandler getGuiHandler(){
        return guiHandler;
    }

    /**
     * Returns whether permission checks are enforced; when disabled, every player may
     * create and use shops by default.
     *
     * @return {@code true} when permissions are enabled
     */
    public boolean usePerms() {
        return usePerms;
    }

    /**
     * Returns whether players may create shops by placing and filling a shop sign.
     *
     * @return {@code true} when sign-based creation is enabled
     */
    public boolean getAllowCreationMethodSign(){
        return allowCreateMethodSign;
    }

    /**
     * Returns whether players may create shops by clicking the container directly and
     * entering details in chat.
     *
     * @return {@code true} when chest-based creation is enabled
     */
    public boolean getAllowCreationMethodChest(){
        return allowCreateMethodChest;
    }

    /**
     * Returns how many seconds a player has to complete a pending shop creation before
     * the creation process expires.
     *
     * @return the shop creation timeout in seconds
     */
    public int getShopCreationTimeout(){
        return shopCreationTimeout;
    }

    /**
     * Returns the configured currency type, such as {@link CurrencyType#VAULT} for the
     * VaultUnlocked economy or {@link CurrencyType#ITEM} for a physical item currency.
     *
     * @return the active currency type
     */
    public CurrencyType getCurrencyType() {
        return currencyType;
    }

    // Simplified WorldGuard configuration getter
    public WorldGuardHook.WorldGuardConfig getWorldGuardConfig() {
        return integrationManager != null ? integrationManager.getWorldGuardConfig() : null;
    }

    /**
     * Returns whether WorldGuard is installed and its integration is enabled in the
     * config, delegating to the {@link IntegrationManager}.
     *
     * @return {@code true} when WorldGuard region rules apply to shops
     */
    public boolean worldGuardExists() {
        return integrationManager != null && integrationManager.worldGuardExists();
    }

    /** Reports whether the WorldGuard soft integration is active; mirrors {@link #worldGuardExists()}. */
    public boolean isWorldGuardIntegrationEnabled() { return worldGuardExists(); }
    /** Reports whether the LWC protection soft integration is enabled in the config. */
    public boolean isLwcIntegrationEnabled() { return lwcIntegrationEnabled; }
    /** Reports whether the BentoBox island-protection soft integration is enabled in the config. */
    public boolean isBentoBoxIntegrationEnabled() { return bentoBoxIntegrationEnabled; }
    /** Reports whether the AdvancedRegionMarket region soft integration is enabled in the config. */
    public boolean isAdvancedRegionMarketIntegrationEnabled() { return advancedRegionMarketIntegrationEnabled; }
    /** Reports whether the PlotSquared plot-protection soft integration is enabled in the config. */
    public boolean isPlotSquaredIntegrationEnabled() { return plotSquaredIntegrationEnabled; }
    /** Reports whether the Bolt lock-trust soft integration is enabled in the config. */
    public boolean isBoltTrustIntegrationEnabled() { return boltTrustIntegrationEnabled; }
    /** Reports whether the BlockProt trust soft integration is enabled in the config. */
    public boolean isBlockProtTrustIntegrationEnabled() { return blockProtTrustIntegrationEnabled; }
    /** Reports whether the CashierLock trust soft integration is enabled in the config. */
    public boolean isCashierLockTrustIntegrationEnabled() { return cashierLockTrustIntegrationEnabled; }
    /** Reports whether the GriefPrevention claim-protection soft integration is enabled in the config. */
    public boolean isGriefPreventionIntegrationEnabled() { return griefPreventionIntegrationEnabled; }
    /** Reports whether the Geyser/Floodgate Bedrock-player soft integration is enabled in the config. */
    public boolean isGeyserIntegrationEnabled() { return geyserIntegrationEnabled; }
    /**
     * Returns whether an Arclight hybrid (Forge + Bukkit) server was detected.
     *
     * <p>Detection state is tracked by the config and integration layers; this
     * plugin-level flag is retained for compatibility and is not populated by the
     * current startup flow.</p>
     *
     * @return {@code true} when Arclight was detected
     */
    public boolean arclightExists() { return arclightExists; }

    /**
     * Returns whether the Towny integration hook is active, delegating to the
     * {@link IntegrationManager}; {@code false} before integrations initialize.
     *
     * @return {@code true} when Towny town rules gate shop usage and creation
     */
    public boolean hookTowny(){
        return integrationManager != null && integrationManager.hookTowny();
    }

    /**
     * Returns the plugin-level default {@link DisplayType} for new shop displays.
     *
     * <p>This legacy field-based accessor is not populated by the current startup flow;
     * the parsed config value lives in {@link ConfigManager#getDisplayType()}.</p>
     *
     * @return the configured display type, or {@code null} when unset
     */
    public DisplayType getDisplayType(){
        return displayType;
    }

    /**
     * Returns the plugin-level option controlling when shop display hover text is shown.
     *
     * <p>This legacy field-based accessor is not populated by the current startup flow;
     * the parsed config value lives in {@link ConfigManager#getDisplayTagOption()}.</p>
     *
     * @return the configured display tag option, or {@code null} when unset
     */
    public DisplayTagOption getDisplayTagOption(){
        return displayTagOption;
    }

    /**
     * Returns the plugin-level sequence of display types cycled by the
     * {@link ShopAction#CYCLE_DISPLAY} action.
     *
     * <p>This legacy field-based accessor is not populated by the current startup flow;
     * the parsed config value lives in {@link ConfigManager#getDisplayCycle()}.</p>
     *
     * @return the configured display cycle, or {@code null} when unset
     */
    public DisplayType[] getDisplayCycle(){
        return displayCycle;
    }

    /**
     * Returns whether transactions only complete when item durability matches the shop's
     * stored item.
     *
     * @return {@code true} when durability differences block transactions
     */
    public boolean checkItemDurability(){
        return checkItemDurability;
    }
    /**
     * Returns whether anvil "repair cost" differences are ignored, so repaired or merged
     * items still match the shop's stored item.
     *
     * @return {@code true} when repair cost metadata is ignored during item matching
     */
    public boolean ignoreItemRepairCost(){
        return ignoreItemRepairCost;
    }

    /**
     * Returns whether creative players may pick an item from their hotbar to search for
     * shops selling it.
     *
     * @return {@code true} when creative item selection is enabled
     */
    public boolean allowCreativeSelection(){
        return allowCreativeSelection;
    }

    /**
     * Returns whether a shop's display is forced to {@link DisplayType#NONE} when its
     * display entity cannot be spawned (for example when the space is blocked or
     * protected).
     *
     * @return {@code true} when blocked displays fall back to no display
     */
    public boolean forceDisplayToNoneIfBlocked() {
        return forceDisplayToNoneIfBlocked;
    }

    /**
     * Returns the light level emitted by shop display entities; {@code 0} keeps the
     * natural light at the display's location.
     *
     * @return the display brightness override (0-15), or 0 for default lighting
     */
    public int getDisplayLightLevel(){
        return displayLightLevel;
    }

    /**
     * Returns whether item frames used by shop displays render as glowing.
     *
     * @return {@code true} when display item frames glow
     */
    public boolean getGlowingItemFrame(){
        return setGlowingItemFrame;
    }

    /**
     * Returns how many hours a shop owner may be offline before their shops are
     * automatically deleted; {@code 0} disables automatic cleanup.
     *
     * @return the offline threshold in hours, or 0 when disabled
     */
    public int getHoursOfflineToRemoveShops(){
        return hoursOfflineToRemoveShops;
    }

    /**
     * Returns whether transaction and interaction sound effects are played.
     *
     * @return {@code true} when shop sounds are enabled
     */
    public boolean playSounds(){
        return playSounds;
    }

    /**
     * Returns whether particle effects accompany shop interactions.
     *
     * @return {@code true} when shop effects are enabled
     */
    public boolean playEffects(){
        return playEffects;
    }

    /**
     * Returns whether shop sign text renders as glowing.
     *
     * @return {@code true} when glowing sign text is enabled
     */
    public boolean getGlowingSignText(){
        return setGlowingSignText;
    }

    /**
     * Returns the enabled price suffixes as a value-ordered map of minimum amount to
     * suffix label (for example {@code 1000.0 -> "k"}) used to abbreviate large prices.
     *
     * @return a navigable map from suffix threshold to suffix label
     */
    public NavigableMap<Double, String> getPriceSuffixes(){
        return priceSuffixes;
    }

    /**
     * Returns the smallest price that receives suffix formatting (e.g. {@code 10000}
     * renders as {@code 10k}); smaller prices render in full.
     *
     * @return the suffix formatting threshold, or {@code null} when unset
     */
    public Double getPriceSuffixMinimumValue(){
        return priceSuffixMinimumValue;
    }

    /**
     * Returns whether the chest-based shop GUI is enabled for browsing and managing
     * shops.
     *
     * @return {@code true} when the GUI is enabled
     */
    public boolean useGUI(){
        return enableGUI;
    }

    /**
     * Returns the item used to represent gamble shops on signs and in GUI menus; set it
     * with {@link #setGambleDisplayItem(ItemStack)}.
     *
     * @return the configured gamble display item
     */
    public ItemStack getGambleDisplayItem(){
        return gambleDisplayItem;
    }

    /**
     * Returns the physical item used as currency when {@link #getCurrencyType()} is
     * {@link CurrencyType#ITEM}.
     *
     * @return the item currency stack, or {@code null} when using a Vault-based economy
     */
    public ItemStack getItemCurrency() {
        return itemCurrency;
    }

    /**
     * Returns the deferred owner of the configured player-head currency.
     *
     * @return the owner UUID, or {@code null} when no profile restoration is required
     */
    public UUID getItemCurrencyHeadOwner() {
        return itemCurrencyHeadOwner;
    }

    /**
     * Creates a private currency stack without discarding a deferred player-head identity.
     * An unresolved identity fails closed and schedules at most the cache's deduplicated lookup.
     *
     * @return a resolved currency copy, or {@code null} when the currency cannot be used safely
     */
    public ItemStack getResolvedItemCurrency() {
        ItemStack configured = itemCurrency;
        if (configured == null) return null;
        ItemStack resolved = configured.clone();
        UUID owner = itemCurrencyHeadOwner;
        if (owner != null && !PlayerHeadCache.attachCompleteProfile(resolved, owner)) {
            PlayerHeadCache.requestResolution(owner);
            return null;
        }
        return resolved;
    }

    /**
     * Returns whether shop owners receive notifications for transactions that occurred
     * while they were offline; requires file or database transaction logging.
     *
     * @return {@code true} when offline purchase notifications are enabled
     */
    public boolean offlinePurchaseNotificationsEnabled() {
        return offlinePurchaseNotificationsEnabled;
    }

    private Boolean isMockBukkit = null;
    /**
     * Returns whether the server is a MockBukkit test server, detected once from the
     * server package name and cached.
     *
     * @return {@code true} when running under MockBukkit
     */
    public boolean isMockBukkit() { 
        if (this.isMockBukkit == null) {
            this.isMockBukkit = plugin.getServer().getClass().getPackage().getName().contains("mockbukkit");
        }
        return this.isMockBukkit;
    }

    /**
     * Sets the item used as currency and persists it to {@code Data/itemCurrency.yml} so
     * the choice survives restarts.
     *
     * @param itemCurrency the item stack to use as currency
     */
    public void setItemCurrency(ItemStack itemCurrency){
        ItemStack normalized = itemCurrency == null ? null : itemCurrency.clone();
        UUID pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        this.itemCurrency = normalized;
        this.itemCurrencyHeadOwner = pendingOwner;

        try {
            File fileDirectory = new File(getDataFolder(), "Data");
            File itemCurrencyFile = new File(fileDirectory, "itemCurrency.yml");
            YamlConfiguration currencyConfig = SkullConfigSanitizer.load(itemCurrencyFile).config();
            currencyConfig.set("item", plugin.getItemCurrency());
            currencyConfig.set("itemHeadOwner", itemCurrencyHeadOwner == null ? null : itemCurrencyHeadOwner.toString());
            currencyConfig.save(itemCurrencyFile);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Error saving item currency to file: Data/itemCurrency.yml", e);
        }
    }

    /**
     * Sets the item displayed for gamble shops, persists it to
     * {@code Data/gambleDisplayItem.yml}, and reloads the plugin so the change applies
     * immediately.
     *
     * @param is the item stack to display for gamble shops
     */
    public void setGambleDisplayItem(ItemStack is){
        ItemStack normalized = is == null ? null : is.clone();
        UUID pendingOwner;
        try {
            pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        } catch (IllegalArgumentException e) {
            getLogger().warning("Gamble display was not changed: " + e.getMessage());
            return;
        }
        if (pendingOwner != null) {
            getLogger().warning("Gamble display was not changed because its player-head profile is unresolved. "
                    + "Use a fully textured head and try again.");
            return;
        }
        this.gambleDisplayItem = normalized;

        try{
            File fileDirectory = new File(plugin.getDataFolder(), "Data");
            File gambleDisplayFile = new File(fileDirectory, "gambleDisplayItem.yml");
            if (!gambleDisplayFile.exists()) {
                gambleDisplayFile.getParentFile().mkdirs();
                gambleDisplayFile.createNewFile();
            }
            YamlConfiguration config = SkullConfigSanitizer.load(gambleDisplayFile).config();

            config.set("GAMBLE_DISPLAY", normalized);
            config.save(gambleDisplayFile);

            plugin.reload();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Error saving gamble display item to file: Data/gambleDisplayItem.yml", e);
        }
    }

    /**
     * Returns the display name of the currency used when building price strings.
     *
     * @return the configured currency name
     */
    public String getCurrencyName() {
        // For ITEM currency, derive the display name from itemCurrency (the stack actually charged
        // in trades) so it stays in sync after setItemCurrency() and across reload(), instead of
        // reflecting the static currency.name from config.yml which setcurrency never updates.
        // VAULT / EXPERIENCE keep using the configured currency.name.
        if (currencyType == CurrencyType.ITEM && itemCurrency != null && itemNameUtil != null) {
            String plain = PlainTextComponentSerializer.plainText().serialize(itemNameUtil.getName(itemCurrency));
            if (plain != null && !plain.isBlank()) {
                return plain;
            }
        }
        return currencyName;
    }

    /**
     * Returns the base command alias registered for the plugin in addition to
     * {@code /ShopRevanced}.
     *
     * @return the configured command alias
     */
    public String getCommandAlias(){
        return commandAlias;
    }

    /**
     * Formats a price with the configured currency template, substituting {@code [name]}
     * and {@code [price]}; returns the free-price word when the price is zero.
     *
     * <p>Vault prices always use abbreviated formatting; for item currency,
     * {@code pricePer} selects per-item formatting (fractional amounts allowed) over a
     * whole-number total.</p>
     *
     * @param price    the price to format
     * @param pricePer whether the price is a per-item price rather than a total
     * @return the formatted price string
     */
    public String getPriceString(double price, boolean pricePer){
        if(price == 0){
            return ShopRevancedMessage.getFreePriceWord();
        }

        String format = currencyFormat;

        if(format.contains("[name]")){
            format = format.replace("[name]", getCurrencyName());
        }
        if(format.contains("[price]")){
            if(currencyType == CurrencyType.VAULT) {
                return format.replace("[price]", UtilMethods.formatLongToKString(price, true));
                //return format.replace("[price]", new DecimalFormat("0.00").format(price).toString());
            }
            else if(pricePer) {
                return format.replace("[price]", UtilMethods.formatLongToKString(price, false));
                //return format.replace("[price]", new DecimalFormat("#.##").format(price).toString());
            }
            else
                return format.replace("[price]", ""+(int)price);
        }
        return format;
    }

    /**
     * Formats a combo shop's buy and sell prices as a single {@code buy/sell} string
     * using the same currency template as {@link #getPriceString(double, boolean)}.
     *
     * @param price     the buy price to format
     * @param priceSell the sell price to format
     * @param pricePer  whether the prices are per-item prices rather than totals
     * @return the formatted {@code buy/sell} price string
     */
    public String getPriceComboString(double price, double priceSell, boolean pricePer){
        if(price == 0){
            return ShopRevancedMessage.getFreePriceWord();
        }

        String format = currencyFormat;

        if(format.contains("[name]")){
            format = format.replace("[name]", getCurrencyName());
        }
        if(format.contains("[price]")){
            if(currencyType == CurrencyType.VAULT)
                //return format.replace("[price]", new DecimalFormat("0.00").format(price)+"/"+new DecimalFormat("0.00").format(priceSell).toString());
            return format.replace("[price]", UtilMethods.formatLongToKString(price, true)+"/"+UtilMethods.formatLongToKString(priceSell, true));
            else if(pricePer)
                //return format.replace("[price]", new DecimalFormat("#.##").format(price).toString()+"/"+new DecimalFormat("0.00").format(priceSell).toString());
                return format.replace("[price]", UtilMethods.formatLongToKString(price, false)+"/"+UtilMethods.formatLongToKString(priceSell, true));
            else
                return format.replace("[price]", ""+(int)price+"/"+(int)priceSell);
        }
        return format;
    }

    /**
     * Returns the percentage of each transaction collected as server tax.
     *
     * @return the transaction tax percentage (0-100)
     */
    public double getTaxPercent(){
        return taxPercent;
    }

    /**
     * Returns the VaultUnlocked economy provider, attempting to hook it on first call via
     * {@code setupEconomy()}.
     *
     * @return the economy provider, or {@code null} when item currency is in use or no
     *         provider is registered
     */
    public Economy getEconomy() {

        if (econ == null) {
            setupEconomy();
        }

        return econ;
    }

    /**
     * Returns whether the currency supports fractional (decimal) amounts instead of only
     * whole numbers.
     *
     * @return {@code true} when fractional currency amounts are allowed
     */
    public boolean getAllowFractionalCurrency() { 
        return allowFractionalCurrency;
    }

    /**
     * Returns the container materials players are allowed to turn into shops.
     *
     * @return the list of enabled shop container materials
     */
    public List<Material> getEnabledContainers(){
        return enabledContainers;
    }

    /**
     * Returns whether combo shop sign sides are swapped so the left side sells and the
     * right side buys instead of the default arrangement.
     *
     * @return {@code true} when combo shops are inverted
     */
    public boolean inverseComboShops(){
        return inverseComboShops;
    }

    /**
     * Returns the currency amount charged to create a shop.
     *
     * @return the shop creation cost
     */
    public double getCreationCost(){
        return creationCost;
    }

    /**
     * Returns the currency amount charged to destroy a shop.
     *
     * @return the shop destruction cost
     */
    public double getDestructionCost(){
        return destructionCost;
    }

    /**
     * Returns whether players must sneak to destroy a shop, guarding against accidental
     * removals.
     *
     * @return {@code true} when sneaking is required to destroy shops
     */
    public boolean getDestroyShopRequiresSneak(){
        return destroyShopRequiresSneak;
    }

    /**
     * Returns the currency amount charged to teleport to a shop via the GUI.
     *
     * @return the shop teleport cost
     */
    public double getTeleportCost(){
        return teleportCost;
    }

    /**
     * Returns how long a player must wait between shop teleports.
     *
     * @return the teleport cooldown in seconds
     */
    public double getTeleportCooldown(){
        return teleportCooldown;
    }

    /**
     * Returns whether the creation cost is refunded to the shop creator when the shop is
     * destroyed.
     *
     * @return {@code true} when creation costs are returned on destruction
     */
    public boolean returnCreationCost(){
        return returnCreationCost;
    }

    /**
     * Returns whether shops may complete partial sales at a prorated rate when stock,
     * funds, or inventory space fall short of the full amount.
     *
     * @return {@code true} when partial sales are permitted
     */
    public boolean getAllowPartialSales(){
        return allowPartialSales;

    }

    /**
     * Returns the shared utility that resolves item display names for signs, messages,
     * and GUI menus.
     *
     * @return the shared {@link ItemNameUtil}
     */
    public ItemNameUtil getItemNameUtil(){
        return itemNameUtil;
    }

    /**
     * Returns the creation utility that builds new shops from player input during the
     * sign- and chat-based creation flows.
     *
     * @return the shared {@link ShopRevancedCreationUtil}
     */
    public ShopRevancedCreationUtil getShopRevancedCreationUtil(){
        return shopRevancedCreationUtil;
    }

    /**
     * Returns the configured {@code itemList} mode restricting which items may be sold
     * in shops: an allow list, a deny list, or {@link ItemListType#NONE} for no
     * restriction.
     *
     * @return the configured item list type
     */
    public ItemListType getItemListType(){
        return itemListType;
    }

    /**
     * Returns the names of worlds where creating shops is disallowed.
     *
     * @return the configured world blacklist
     */
    public List<String> getWorldBlacklist(){
        return worldBlackList;
    }

    /**
     * Returns the shop action bound to a click type by the {@code actionMappings}
     * config section.
     *
     * @param shopClickType the click type performed on a shop
     * @return the mapped {@link ShopAction}, or {@code null} when the click type is
     *         unmapped
     */
    public ShopAction getShopAction(ShopClickType shopClickType){
        return clickTypeActionMap.get(shopClickType);
    }

    /**
     * Returns the persistent-data key used to identify a shop GUI icon's sign location.
     *
     * @return the initialized sign-location key
     */
    public NamespacedKey getSignLocationNameSpacedKey(){
        return configManager.getSignLocationNameSpacedKey();
    }

    /**
     * Returns the persistent-data key used to identify a player GUI head's owner.
     *
     * @return the initialized player-UUID key
     */
    public NamespacedKey getPlayerUUIDNameSpacedKey(){
        return configManager.getPlayerUUIDNameSpacedKey();
    }

    /**
     * Returns the transaction log handler that persists transaction diagnostics to file
     * or database and powers offline purchase notifications.
     *
     * @return the shared {@link LogHandler}
     */
    public LogHandler getLogHandler(){
        return logHandler;
    }

    // Getter for FoliaLib
    /**
     * Returns the FoliaLib wrapper used for all Folia-compatible, region- and
     * entity-owned task scheduling.
     *
     * @return the shared {@link FoliaLib} instance, or {@code null} before
     *         {@link #onEnable()}
     */
    public FoliaLib getFoliaLib() {
        return foliaLib;
    }

    /**
     * Returns how often shop displays are checked and streamed to nearby players;
     * lower values make displays appear faster at a higher performance cost.
     *
     * @return the display processing interval in seconds
     */
    public double getDisplayProcessInterval() {
        return displayProcessInterval;
    }
    
    /**
     * Returns how far a player must move before nearby shop displays are re-evaluated,
     * throttling display work for stationary players.
     *
     * @return the display movement threshold in blocks
     */
    public double getDisplayMovementThreshold() {
        return displayMovementThreshold;
    }

    /**
     * Gets the maximum distance at which ShopRevanced displays will be shown to players.
     * Higher values will show shops from further away but may cause client lag.
     * 
     * @return The maximum display distance in blocks
     */
    public double getMaxShopDisplayDistance() {
        return maxShopDisplayDistance;
    }

    /**
     * Gets the radius (in chunks) around a player to search for shops.
     * Each increment searches exponentially more chunks (1=3x3 area, 2=5x5 area, 3=7x7 area).
     * 
     * @return The ShopRevanced search radius in chunks
     */
    public int getShopSearchRadius() {
        return shopSearchRadius;
    }

    /**
     * Gets the number of ShopRevanced displays to process in a single batch when sending to a player.
     * This controls how many displays are sent at once to create a smoother appearance.
     * 
     * @return The batch size for ShopRevanced display processing
     */
    public int getDisplayBatchSize() {
        return displayBatchSize;
    }

    /**
     * Gets the delay between batches of ShopRevanced displays in server ticks (20 ticks = 1 second).
     * Higher values create a smoother appearance but take longer to show all displays.
     * 
     * @return The delay in ticks between display batches
     */
    public int getDisplayBatchDelay() {
        return displayBatchDelay;
    }

    /**
     * Gets whether players are allowed to use their own shops.
     *
     * @return {@code true} when own-shop usage is enabled
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link DebugBridge#get()} instead.
     */
    @Deprecated
    public boolean getDebug_allowUseOwnShop() {
        return DebugBridge.get().allowUseOwnShop();
    }

    /**
     * Gets whether verbose transaction diagnostics are enabled.
     *
     * @return {@code true} when transaction debug logging is enabled
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link DebugBridge#get()} instead.
     */
    @Deprecated
    public boolean getDebug_transactionDebugLogs() {
        return DebugBridge.get().transactionDebugLogs();
    }

    /**
     * Gets the shop creation cooldown.
     *
     * @return The cooldown in milliseconds
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link DebugBridge#get()} instead.
     */
    @Deprecated
    public int getDebug_shopCreateCooldown() {
        return DebugBridge.get().shopCreateCooldown();
    }

    /**
     * Gets whether every shop is force-resaved after loading.
     *
     * @return {@code true} when force-resave is enabled
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link DebugBridge#get()} instead.
     */
    @Deprecated
    public boolean getDebug_forceResaveAll() {
        return DebugBridge.get().forceResaveAll();
    }
}






