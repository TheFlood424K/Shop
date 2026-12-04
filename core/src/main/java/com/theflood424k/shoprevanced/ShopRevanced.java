package com.theflood424k.shoprevanced;

import com.theflood424k.shoprevanced.config.ConfigManager;
import com.theflood424k.shoprevanced.config.ConfigValidator;
import com.theflood424k.shoprevanced.display.DisplayTagOption;
import com.theflood424k.shoprevanced.display.DisplayType;
import com.theflood424k.shoprevanced.gui.ShopGUIListener;
import com.theflood424k.shoprevanced.handler.*;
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
    private boolean debug_allowUseOwnShop;
    private boolean debug_transactionDebugLogs;
    private int debug_shopCreateCooldown;
    private boolean debug_forceResaveAll;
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

    public static ShopRevanced getPlugin() {
        return plugin;
    }

    public static boolean loggedDisplayDisabledWarning = false;

    // Return the custom ShopRevancedLogger so that we can log at higher levels.
    @Override
    public ShopRevancedLogger getLogger() { return logger; }

    public ConfigManager getConfigManager() { return configManager; }

    @Override
    public void onLoad(){
        configManager = new ConfigManager(this);
        configManager.loadConfigs();
    }

    @Override
    public void onEnable() {
        plugin = this;

        // Initialize FoliaLib
        foliaLib = new FoliaLib(this);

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
            e.printStackTrace();
        }

        try {
            ConfigUpdater.update(plugin, "chatConfig.yml", chatConfigFile, new ArrayList<>());
        } catch (IOException e) {
            e.printStackTrace();
        }

        try {
            ConfigUpdater.update(plugin, "signConfig.yml", signConfigFile, new ArrayList<>());
        } catch (IOException e) {
            e.printStackTrace();
        }

        try {
            ConfigUpdater.update(plugin, "displayConfig.yml", displayConfigFile, new ArrayList<>());
        } catch (IOException e) {
            e.printStackTrace();
        }

        configManager.reloadConfig();

        // Fail-fast validation of configuration values before integrations/economy setup.
        try {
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
        debug_allowUseOwnShop = config.getBoolean("debug.allowUseOwnShop");
        debug_transactionDebugLogs = config.getBoolean("debug.transactionDebugLogs");
        debug_shopCreateCooldown = config.getInt("debug.shopCreateCooldown");
        debug_forceResaveAll = config.getBoolean("debug.forceResaveAll");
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
        new CommandHandler(this, null, commandAlias, "Base command for the ShopRevanced plugin", "/ShopRevanced", new ArrayList(Arrays.asList(commandAlias)));

        guiHandler = new ShopRevancedGuiHandler(plugin);
        shopRevancedHandler = new ShopRevancedHandler(plugin);
        guiHandler.loadIconsAndTitles();
        logHandler = new LogHandler(plugin, config);
        runStartupLogConversion(configFile);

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

        int bstatsPluginId = 25211;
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

        debug_allowUseOwnShop = config.getBoolean("debug.allowUseOwnShop");
        debug_transactionDebugLogs = config.getBoolean("debug.transactionDebugLogs");
        debug_shopCreateCooldown = config.getInt("debug.shopCreateCooldown");
        debug_forceResaveAll = config.getBoolean("debug.forceResaveAll");

        displayListener.startRepeatingDisplayViewTask();

        this.getLogger().info("Enabled ShopRevanced " + this.getDescription().getVersion());

        if(checkUpdates){
            new UpdateChecker(this).checkForUpdate();
        }
    }

    /**
     * Runs the automatic or one-shot log data conversion at startup.
     *
     * <p>The backend used at the last successful startup is recorded in {@code logging-state.yml}.
     * When {@code logging.type} differs from it, the previous backend's log history is copied into
     * the new backend automatically; the copy is verified against the source row counts before it
     * commits. An explicit {@code logging.convertFrom} key takes precedence for one run and is
     * cleared from config.yml on success. The recorded backend is only updated once the conversion
     * is verified, so a failed conversion is retried on the next startup.</p>
     *
     * @param configFile the plugin's config.yml file
     */
    private void runStartupLogConversion(File configFile) {
        String explicitSource = YamlConfiguration.loadConfiguration(configFile).getString("logging.convertFrom", "");
        if (explicitSource == null) {
            explicitSource = "";
        }
        explicitSource = explicitSource.trim();

        if (logHandler == null || !logHandler.isEnabled() || logHandler.getActiveBackendType() == null) {
            if (!explicitSource.isBlank()) {
                getLogger().warning("logging.convertFrom is set to '" + explicitSource + "' but database logging is not enabled; conversion was skipped and will be retried on the next startup.");
            }
            // Leave the recorded backend untouched so a later switch can still convert automatically.
            return;
        }

        DataUpgradeHandler.Backend currentBackend = logHandler.getActiveBackendType();
        DataUpgradeHandler.Backend lastBackend = readLastBackend();

        String sourceType;
        boolean explicitKey;
        if (!explicitSource.isBlank()) {
            sourceType = explicitSource;
            explicitKey = true;
            getLogger().info("Converting log data from " + sourceType + " into the active " + currentBackend.name() + " log database...");
        }
        else if (lastBackend != null && lastBackend != currentBackend) {
            sourceType = lastBackend.name();
            explicitKey = false;
            getLogger().info("Log database backend changed from " + lastBackend.name() + " to " + currentBackend.name() + " since the last startup; converting log data automatically...");
        }
        else {
            recordLastBackend(currentBackend);
            return;
        }

        String conversionSource = sourceType;
        logHandler.convertFrom(sourceType, (result, error) -> {
            if (error != null) {
                getLogger().warning("Log data conversion from " + conversionSource + " failed: " + error + " The target database was left unchanged; conversion will be retried on the next startup.");
                return;
            }
            getLogger().info("Log data conversion finished: copied " + result.transactionsCopied() + " transactions and " + result.actionsCopied() + " actions from " + conversionSource + " to " + currentBackend.name() + "; row counts verified, no data loss.");
            recordLastBackend(currentBackend);
            if (explicitKey) {
                clearConvertFromKey(configFile);
            }
        });
    }

    /**
     * Reads the log database backend recorded at the last successful startup.
     *
     * @return the recorded backend, or null when no state is recorded or the value is unreadable
     */
    private DataUpgradeHandler.Backend readLastBackend() {
        File stateFile = new File(getDataFolder(), "logging-state.yml");
        if (!stateFile.exists()) {
            return null;
        }
        String value = YamlConfiguration.loadConfiguration(stateFile).getString("lastBackend", "");
        return DataUpgradeHandler.Backend.parse(value);
    }

    /**
     * Records the log database backend of a successful startup in {@code logging-state.yml}.
     *
     * @param backend the backend this startup is logging to
     */
    private void recordLastBackend(DataUpgradeHandler.Backend backend) {
        if (backend == null) {
            return;
        }
        File stateFile = new File(getDataFolder(), "logging-state.yml");
        if (stateFile.exists()) {
            String existing = YamlConfiguration.loadConfiguration(stateFile).getString("lastBackend", "");
            if (existing != null && backend.name().equalsIgnoreCase(existing.trim())) {
                return;
            }
        }
        try {
            YamlConfiguration state = new YamlConfiguration();
            state.options().header("Backend (FILE, MYSQL, or MARIADB) the log database used at the last\nsuccessful startup. Managed by ShopRevanced; it drives the automatic log\ndata conversion when logging.type changes.");
            state.set("lastBackend", backend.name());
            state.save(stateFile);
        } catch (IOException e) {
            getLogger().warning("Could not record the log database backend in logging-state.yml; the next backend change may not be detected for automatic conversion. " + e.getMessage());
        }
    }

    private void clearConvertFromKey(File configFile) {
        try {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
            config.set("logging.convertFrom", "");
            config.save(configFile);
        } catch (IOException e) {
            getLogger().warning("Could not clear logging.convertFrom in config.yml; the conversion may run again on the next startup. " + e.getMessage());
        }
    }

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

    private boolean setupEconomy() {
        boolean connected = configManager.setupEconomy();
        econ = connected ? configManager.getEconomy() : null;
        return connected;
    }

    public ShopRevancedListener getShopRevancedListener() {
        return shopRevancedListener;
    }

    public DisplayListener getDisplayListener() {
        return displayListener;
    }

    public MiscListener getMiscListener(){
        return miscListener;
    }

    public CreativeSelectionListener getCreativeSelectionListener() {
        return creativeSelectionListener;
    }

    public BucketEmptyListener getBucketEmptyListener() {
        return bucketEmptyListener;
    }

    public ShopCreationProcessManager getShopCreationProcessManager() {
        return shopCreationProcessManager;
    }

    public ShopCreationListener getShopCreationListener() {
        return shopCreationListener;
    }

    public ShopProtectionListener getShopProtectionListener() {
        return shopProtectionListener;
    }

    public BluemapHookListener getBluemapHookListener() {
        return integrationManager != null ? integrationManager.getBluemapHookListener() : null;
    }

    public TransactionHandler getTransactionHelper() {
        return transactionHandler;
    }

    public ShopRevancedHandler getShopRevancedHandler() {
        return shopRevancedHandler;
    }

    public ShopRevancedGuiHandler getGuiHandler(){
        return guiHandler;
    }

    public boolean usePerms() {
        return usePerms;
    }

    public boolean getAllowCreationMethodSign(){
        return allowCreateMethodSign;
    }

    public boolean getAllowCreationMethodChest(){
        return allowCreateMethodChest;
    }

    public int getShopCreationTimeout(){
        return shopCreationTimeout;
    }

    public CurrencyType getCurrencyType() {
        return currencyType;
    }

    // Simplified WorldGuard configuration getter
    public WorldGuardHook.WorldGuardConfig getWorldGuardConfig() {
        return integrationManager != null ? integrationManager.getWorldGuardConfig() : null;
    }

    public boolean worldGuardExists() {
        return integrationManager != null && integrationManager.worldGuardExists();
    }

    public boolean isWorldGuardIntegrationEnabled() { return worldGuardExists(); }
    public boolean isLwcIntegrationEnabled() { return lwcIntegrationEnabled; }
    public boolean isBentoBoxIntegrationEnabled() { return bentoBoxIntegrationEnabled; }
    public boolean isAdvancedRegionMarketIntegrationEnabled() { return advancedRegionMarketIntegrationEnabled; }
    public boolean isPlotSquaredIntegrationEnabled() { return plotSquaredIntegrationEnabled; }
    public boolean isBoltTrustIntegrationEnabled() { return boltTrustIntegrationEnabled; }
    public boolean isBlockProtTrustIntegrationEnabled() { return blockProtTrustIntegrationEnabled; }
    public boolean isCashierLockTrustIntegrationEnabled() { return cashierLockTrustIntegrationEnabled; }
    public boolean isGriefPreventionIntegrationEnabled() { return griefPreventionIntegrationEnabled; }
    public boolean isGeyserIntegrationEnabled() { return geyserIntegrationEnabled; }
    public boolean arclightExists() { return arclightExists; }

    public boolean hookTowny(){
        return integrationManager != null && integrationManager.hookTowny();
    }

    public DisplayType getDisplayType(){
        return displayType;
    }

    public DisplayTagOption getDisplayTagOption(){
        return displayTagOption;
    }

    public DisplayType[] getDisplayCycle(){
        return displayCycle;
    }

    public boolean checkItemDurability(){
        return checkItemDurability;
    }
    public boolean ignoreItemRepairCost(){
        return ignoreItemRepairCost;
    }

    public boolean allowCreativeSelection(){
        return allowCreativeSelection;
    }

    public boolean forceDisplayToNoneIfBlocked() {
        return forceDisplayToNoneIfBlocked;
    }

    public int getDisplayLightLevel(){
        return displayLightLevel;
    }

    public boolean getGlowingItemFrame(){
        return setGlowingItemFrame;
    }

    public int getHoursOfflineToRemoveShops(){
        return hoursOfflineToRemoveShops;
    }

    public boolean playSounds(){
        return playSounds;
    }

    public boolean playEffects(){
        return playEffects;
    }

    public boolean getGlowingSignText(){
        return setGlowingSignText;
    }

    public NavigableMap<Double, String> getPriceSuffixes(){
        return priceSuffixes;
    }

    public Double getPriceSuffixMinimumValue(){
        return priceSuffixMinimumValue;
    }

    public boolean useGUI(){
        return enableGUI;
    }

    public ItemStack getGambleDisplayItem(){
        return gambleDisplayItem;
    }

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

    public boolean offlinePurchaseNotificationsEnabled() {
        return offlinePurchaseNotificationsEnabled;
    }

    private Boolean isMockBukkit = null;
    public boolean isMockBukkit() { 
        if (this.isMockBukkit == null) {
            this.isMockBukkit = plugin.getServer().getClass().getPackage().getName().contains("mockbukkit");
        }
        return this.isMockBukkit;
    }
    public boolean getDebug_allowUseOwnShop() { return debug_allowUseOwnShop; }
    public boolean getDebug_transactionDebugLogs() { return debug_transactionDebugLogs; }
    public int getDebug_shopCreateCooldown() { return debug_shopCreateCooldown; }
    public boolean getDebug_forceResaveAll() { return debug_forceResaveAll; }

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
            e.printStackTrace();
        }
    }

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
            e.printStackTrace();
        }
    }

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

    public String getCommandAlias(){
        return commandAlias;
    }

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

    public Economy getEconomy() {

        if (econ == null) {
            setupEconomy();
        }

        return econ;
    }

    public boolean getAllowFractionalCurrency() { 
        return allowFractionalCurrency;
    }

    public List<Material> getEnabledContainers(){
        return enabledContainers;
    }

    public boolean inverseComboShops(){
        return inverseComboShops;
    }

    public double getCreationCost(){
        return creationCost;
    }

    public double getDestructionCost(){
        return destructionCost;
    }

    public boolean getDestroyShopRequiresSneak(){
        return destroyShopRequiresSneak;
    }

    public double getTeleportCost(){
        return teleportCost;
    }

    public double getTeleportCooldown(){
        return teleportCooldown;
    }

    public boolean returnCreationCost(){
        return returnCreationCost;
    }

    public boolean getAllowPartialSales(){
        return allowPartialSales;

    }

    public ItemNameUtil getItemNameUtil(){
        return itemNameUtil;
    }

    public ShopRevancedCreationUtil getShopRevancedCreationUtil(){
        return shopRevancedCreationUtil;
    }

    public ItemListType getItemListType(){
        return itemListType;
    }

    public List<String> getWorldBlacklist(){
        return worldBlackList;
    }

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

    public LogHandler getLogHandler(){
        return logHandler;
    }

    // Getter for FoliaLib
    public FoliaLib getFoliaLib() {
        return foliaLib;
    }

    public double getDisplayProcessInterval() {
        return displayProcessInterval;
    }
    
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
}






