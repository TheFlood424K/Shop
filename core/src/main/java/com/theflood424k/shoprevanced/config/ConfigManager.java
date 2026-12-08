package com.theflood424k.shoprevanced.config;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.debug.DebugBridge;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.util.CurrencyType;
import com.theflood424k.shoprevanced.util.DisplayUtil;
import com.theflood424k.shoprevanced.util.ItemListType;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import com.theflood424k.shoprevanced.util.SkullConfigSanitizer;
import com.theflood424k.shoprevanced.util.UtilMethods;
import com.theflood424k.shoprevanced.util.ConfigUpdater;
import com.theflood424k.shoprevanced.integration.WorldGuardHook.WorldGuardConfig;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Centralized configuration manager for ShopRevanced.
 *
 * <p>Owns all YAML config file loading, {@link ConfigUpdater} migrations, and
 * configuration field accessors. ShopRevanced delegates to this class so the
 * main plugin class no longer holds ~80 config fields directly.</p>
 *
 * <p>Config keys are preserved exactly as they were in ShopRevanced so no
 * behavior or config-file changes occur.</p>
 */
public class ConfigManager {

    private final ShopRevanced plugin;

    // Raw YAML configurations
    private YamlConfiguration config;
    private YamlConfiguration chatConfig;
    private YamlConfiguration signConfig;
    private YamlConfiguration displayConfig;

    // Config file references
    private File configFile;
    private File chatConfigFile;
    private File signConfigFile;
    private File displayConfigFile;

    // Config-section world-guard keys (kept as constants for stable lookups)
    private static final String CONFIG_PATH_WORLD_GUARD_ENABLED = "worldGuard.enabled";
    private static final String CONFIG_PATH_LWC_ENABLED = "lwc.enabled";
    private static final String CONFIG_PATH_BENTO_BOX_ENABLED = "bentoBox.enabled";
    private static final String CONFIG_PATH_ADVANCED_REGION_MARKET_ENABLED = "advancedRegionMarket.enabled";
    private static final String CONFIG_PATH_PLOT_SQUARED_ENABLED = "plotSquared.enabled";
    private static final String CONFIG_PATH_BOLT_TRUST_INTEGRATION_ENABLED = "bolt.trustIntegration.enabled";
    private static final String CONFIG_PATH_BLOCK_PROT_TRUST_INTEGRATION_ENABLED = "blockProt.trustIntegration.enabled";
    private static final String CONFIG_PATH_CASHIER_LOCK_TRUST_INTEGRATION_ENABLED = "cashierLock.trustIntegration.enabled";
    private static final String CONFIG_PATH_GRIEF_PREVENTION_ENABLED = "griefprevention.enabled";
    private static final String CONFIG_PATH_GEYSER_ENABLED = "geyser.enabled";

    // ========================================================================
    // Configuration fields (mirrors of former ShopRevanced fields)
    // ========================================================================

    private boolean usePerms;
    private boolean checkUpdates;
    private boolean enableGUI;

    private WorldGuardConfig worldGuardConfig;

    private boolean hookTowny;
    private String commandAlias;
    private com.theflood424k.shoprevanced.display.DisplayType displayType;
    private com.theflood424k.shoprevanced.display.DisplayTagOption displayTagOption;
    private com.theflood424k.shoprevanced.display.DisplayType[] displayCycle;
    private boolean checkItemDurability;
    private boolean ignoreItemRepairCost;
    private boolean allowCreativeSelection;
    private boolean forceDisplayToNoneIfBlocked;
    private int displayLightLevel;
    private boolean setGlowingItemFrame;
    private boolean setGlowingSignText;
    private NavigableMap<Double, String> priceSuffixes;
    private Double priceSuffixMinimumValue;
    private boolean destroyShopRequiresSneak;
    private int hoursOfflineToRemoveShops;
    private boolean playSounds;
    private boolean playEffects;
    private boolean allowCreateMethodSign;
    private boolean allowCreateMethodChest;
    private int shopCreationTimeout;
    private ItemStack gambleDisplayItem;
    private ItemStack itemCurrency;
    private volatile java.util.UUID itemCurrencyHeadOwner;
    private CurrencyType currencyType;
    private String currencyName = "";
    private String currencyFormat = "";
    private boolean allowFractionalCurrency = false;
    private Economy econ;
    private List<Material> enabledContainers;
    private boolean inverseComboShops;
    private double creationCost;
    private double destructionCost;
    private double teleportCost;
    private double teleportCooldown;
    private boolean returnCreationCost;
    private boolean allowPartialSales;
    private boolean offlinePurchaseNotificationsEnabled;
    private ItemListType itemListType;
    private List<String> worldBlackList;
    private Map<com.theflood424k.shoprevanced.util.ShopClickType, com.theflood424k.shoprevanced.util.ShopAction> clickTypeActionMap;
    private NamespacedKey signLocationNameSpacedKey;
    private NamespacedKey playerUUIDNameSpacedKey;

    // ShopRevanced display optimization settings
    private double displayProcessInterval;
    private double displayMovementThreshold;
    private double maxShopDisplayDistance;
    private int shopSearchRadius;
    private int displayBatchSize;
    private int displayBatchDelay;

    // Integration enable flags
    private boolean worldGuardIntegrationEnabled;
    private boolean lwcIntegrationEnabled;
    private boolean bentoBoxIntegrationEnabled;
    private boolean advancedRegionMarketIntegrationEnabled;
    private boolean plotSquaredIntegrationEnabled;
    private boolean boltTrustIntegrationEnabled;
    private boolean blockProtTrustIntegrationEnabled;
    private boolean cashierLockTrustIntegrationEnabled;
    private boolean griefPreventionIntegrationEnabled;
    private boolean geyserIntegrationEnabled;

    // WorldGuard / Arclight detection (resolved at runtime)
    private boolean worldGuardExists;
    private Boolean arclightExists;

    /**
     * Binds the manager to {@code plugin} without touching disk; callers must run
     * {@link #loadConfigs()} and {@link #reloadConfig()} before reading values.
     *
     * @param plugin the owning ShopRevanced instance
     */
    public ConfigManager(ShopRevanced plugin) {
        this.plugin = plugin;
    }

    // ========================================================================
    // Lifecycle: load, reload, save
    // ========================================================================

    /**
     * Loads all YAML config files and runs {@link ConfigUpdater} migrations.
     * Called during {@code onEnable} before {@link #reloadConfig()}.
     */
    public void loadConfigs() {
        configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.exists()) {
            configFile.getParentFile().mkdirs();
            UtilMethods.copy(plugin.getResource("config.yml"), configFile);
        }

        chatConfigFile = new File(plugin.getDataFolder(), "chatConfig.yml");
        if (!chatConfigFile.exists()) {
            chatConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(plugin.getResource("chatConfig.yml"), chatConfigFile);
        }

        signConfigFile = new File(plugin.getDataFolder(), "signConfig.yml");
        if (!signConfigFile.exists()) {
            signConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(plugin.getResource("signConfig.yml"), signConfigFile);
        }

        displayConfigFile = new File(plugin.getDataFolder(), "displayConfig.yml");
        if (!displayConfigFile.exists()) {
            displayConfigFile.getParentFile().mkdirs();
            UtilMethods.copy(plugin.getResource("displayConfig.yml"), displayConfigFile);
        }

        try {
            runConfigMigrations(configFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Error running config file migrations for: " + configFile.getAbsolutePath(), e);
        }

        try {
            ConfigUpdater.update(plugin, "chatConfig.yml", chatConfigFile, new ArrayList<>());
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Error updating config file: " + chatConfigFile.getAbsolutePath(), e);
        }

        try {
            ConfigUpdater.update(plugin, "signConfig.yml", signConfigFile, new ArrayList<>());
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Error updating config file: " + signConfigFile.getAbsolutePath(), e);
        }

        try {
            ConfigUpdater.update(plugin, "displayConfig.yml", displayConfigFile, new ArrayList<>());
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Error updating config file: " + displayConfigFile.getAbsolutePath(), e);
        }
    }

    /**
     * Reloads configuration values from the YAML files into memory.
     * Called during {@code onEnable} and {@code reload()}.
     */
    public void reloadConfig() {
        config = SkullConfigSanitizer.load(configFile).config();
        chatConfig = SkullConfigSanitizer.load(chatConfigFile).config();
        signConfig = SkullConfigSanitizer.load(signConfigFile).config();
        displayConfig = SkullConfigSanitizer.load(displayConfigFile).config();

        // Load logger values
        plugin.getLogger().setLogLevel(config.getString("logLevel"));
        plugin.getLogger().enableColor(config.getBoolean("enableLogColor"));

        signLocationNameSpacedKey = new NamespacedKey(plugin, "signLocation");
        playerUUIDNameSpacedKey = new NamespacedKey(plugin, "playerUUID");

        allowCreateMethodSign = config.getBoolean("creationMethod.placeSign");
        allowCreateMethodChest = config.getBoolean("creationMethod.hitChest");
        // Default keeps pre-existing configs (which lack this key) working instead of
        // collapsing to 0 seconds, which would time creation out immediately.
        shopCreationTimeout = config.getInt("shopCreationTimeout", 120);

        usePerms = config.getBoolean("usePermissions");
        checkUpdates = config.getBoolean("checkUpdates");
        enableGUI = config.getBoolean("enableGUI");
        String configuredCommandAlias = config.getString("commandAlias");
        commandAlias = configuredCommandAlias == null || configuredCommandAlias.isBlank()
                ? "shop"
                : configuredCommandAlias.trim();

        // The base command is registered with this alias; a null or blank value would
        // make CommandHandler's registration fail silently and drop every /shop command.
        commandAlias = config.getString("commandAlias", "shop");
        if (commandAlias == null || commandAlias.isBlank()) {
            commandAlias = "shop";
        }

        worldGuardIntegrationEnabled = config.getBoolean(CONFIG_PATH_WORLD_GUARD_ENABLED, true);
        lwcIntegrationEnabled = config.getBoolean(CONFIG_PATH_LWC_ENABLED, true);
        bentoBoxIntegrationEnabled = config.getBoolean(CONFIG_PATH_BENTO_BOX_ENABLED, true);
        advancedRegionMarketIntegrationEnabled = config.getBoolean(CONFIG_PATH_ADVANCED_REGION_MARKET_ENABLED, true);
        plotSquaredIntegrationEnabled = config.getBoolean(CONFIG_PATH_PLOT_SQUARED_ENABLED, true);
        boltTrustIntegrationEnabled = config.getBoolean(CONFIG_PATH_BOLT_TRUST_INTEGRATION_ENABLED, true);
        blockProtTrustIntegrationEnabled = config.getBoolean(CONFIG_PATH_BLOCK_PROT_TRUST_INTEGRATION_ENABLED, true);
        cashierLockTrustIntegrationEnabled = config.getBoolean(CONFIG_PATH_CASHIER_LOCK_TRUST_INTEGRATION_ENABLED, true);
        griefPreventionIntegrationEnabled = config.getBoolean(CONFIG_PATH_GRIEF_PREVENTION_ENABLED, true);
        geyserIntegrationEnabled = config.getBoolean(CONFIG_PATH_GEYSER_ENABLED, true);

        hookTowny = config.getBoolean("hookTowny");

        displayType = enumConstantCaseInsensitive(
                com.theflood424k.shoprevanced.display.DisplayType.class,
                config.getString("displayType"),
                com.theflood424k.shoprevanced.display.DisplayType.ITEM);

        displayTagOption = enumConstantCaseInsensitive(
                com.theflood424k.shoprevanced.display.DisplayTagOption.class,
                config.getString("displayNameTags"),
                com.theflood424k.shoprevanced.display.DisplayTagOption.NONE);

        List<String> cycle = config.getStringList("displayCycle");
        if (cycle.isEmpty()) {
            for (com.theflood424k.shoprevanced.display.DisplayType dt : com.theflood424k.shoprevanced.display.DisplayType.values()) {
                cycle.add(dt.name());
            }
        }

        List<com.theflood424k.shoprevanced.display.DisplayType> parsedCycle = new ArrayList<>();
        for (String entry : cycle) {
            com.theflood424k.shoprevanced.display.DisplayType parsed =
                    enumConstantCaseInsensitive(com.theflood424k.shoprevanced.display.DisplayType.class, entry);
            if (parsed != null) {
                parsedCycle.add(parsed);
            }
        }
        displayCycle = parsedCycle.toArray(new com.theflood424k.shoprevanced.display.DisplayType[0]);

        checkItemDurability = config.getBoolean("checkItemDurability");
        ignoreItemRepairCost = config.getBoolean("ignoreItemRepairCost");
        allowCreativeSelection = config.getBoolean("allowCreativeSelection");
        forceDisplayToNoneIfBlocked = config.getBoolean("forceDisplayToNoneIfBlocked");
        displayLightLevel = config.getInt("displayLightLevel");
        setGlowingItemFrame = config.getBoolean("setGlowingItemFrame");
        hoursOfflineToRemoveShops = config.getInt("deletePlayerShopsAfterXHoursOffline");
        playSounds = config.getBoolean("playSounds");
        playEffects = config.getBoolean("playEffects");
        setGlowingSignText = config.getBoolean("setGlowingSignText");

        priceSuffixes = new TreeMap<>();
        for (String suffixKey : config.getConfigurationSection("priceSuffixes").getKeys(false)) {
            if (suffixKey.equals("minimumValue")) {
                priceSuffixMinimumValue = config.getDouble("priceSuffixes.minimumValue");
            } else {
                boolean enabled = config.getBoolean("priceSuffixes." + suffixKey + ".enabled");
                if (enabled) {
                    Double suffixValue = config.getDouble("priceSuffixes." + suffixKey + ".value");
                    priceSuffixes.put(suffixValue, suffixKey);
                }
            }
        }

        destroyShopRequiresSneak = config.getBoolean("destroyShopRequiresSneak");

        currencyType = enumConstantCaseInsensitive(
                CurrencyType.class, config.getString("currency.type"), CurrencyType.ITEM);

        if (currencyType == CurrencyType.VAULT) {
            allowFractionalCurrency = config.getBoolean("allowFractionalCurrency");
        }

        offlinePurchaseNotificationsEnabled = config.getBoolean("offlinePurchaseNotifications.enabled");

        if (offlinePurchaseNotificationsEnabled && config.getString("logging.type").toUpperCase().equals("OFF")) {
            plugin.getLogger().warning("Offline purchase notifications are enabled in `config.yml` but DB logging is set to `OFF`. Offline purchase notifications will be disabled.");
            plugin.getLogger().warning("Please set `logging.type` to `FILE` or setup a database in `config.yml` to enable offline purchase notifications.");
            offlinePurchaseNotificationsEnabled = false;
        }

        // Loading the itemCurrency from a file makes it easier to allow servers to use detailed itemstacks as the server's economy item
        File fileDirectory = new File(plugin.getDataFolder(), "Data");
        if (!fileDirectory.exists()) {
            boolean success = fileDirectory.mkdirs();
            if (!success) {
                plugin.getLogger().severe("[ShopRevanced] Data folder could not be created!");
            }
        }

        File itemCurrencyFile = new File(fileDirectory, "itemCurrency.yml");
        if (itemCurrencyFile.exists()) {
            SkullConfigSanitizer.SanitizedYaml sanitized = SkullConfigSanitizer.load(itemCurrencyFile);
            if (!sanitized.loadSucceeded()) {
                itemCurrency = null;
                itemCurrencyHeadOwner = null;
                plugin.getLogger().severe("Item currency could not be loaded safely; item-currency operations are disabled.");
            }
            YamlConfiguration currencyConfig = sanitized.config();
            itemCurrency = currencyConfig.getItemStack("item");
            itemCurrencyHeadOwner = sanitized.strippedHeadOwners().get("item");
            if (itemCurrencyHeadOwner == null && itemCurrency != null && itemCurrency.getType() == org.bukkit.Material.PLAYER_HEAD) {
                String persistedOwner = currencyConfig.getString("itemHeadOwner");
                if (persistedOwner != null) {
                    try {
                        itemCurrencyHeadOwner = java.util.UUID.fromString(persistedOwner);
                    } catch (IllegalArgumentException e) {
                        itemCurrency = null;
                        plugin.getLogger().severe("Item currency has an invalid deferred player-head owner; item-currency operations are disabled.");
                    }
                }
            }
            if (!sanitized.strippedHeadOwners().isEmpty()
                    && (itemCurrencyHeadOwner == null || sanitized.strippedHeadOwners().size() != 1)) {
                itemCurrency = null;
                itemCurrencyHeadOwner = null;
                plugin.getLogger().severe("Item currency contains a nested unresolved player head; item-currency operations are disabled.");
            }
            if (itemCurrency != null) {
                itemCurrency.setAmount(1);
            }
        } else {
            itemCurrencyHeadOwner = null;
            try {
                itemCurrency = new ItemStack(Material.EMERALD);
                itemCurrencyFile.createNewFile();

                YamlConfiguration currencyConfig = SkullConfigSanitizer.load(itemCurrencyFile).config();
                currencyConfig.set("item", itemCurrency);
                currencyConfig.save(itemCurrencyFile);
            } catch (Exception e) {
                // ignored - fall back to default emerald
            }
        }

        // Load the gamble display item from its file
        File gambleDisplayFile = new File(fileDirectory, "gambleDisplayItem.yml");
        if (!gambleDisplayFile.exists()) {
            gambleDisplayFile.getParentFile().mkdirs();
            UtilMethods.copy(plugin.getResource("GAMBLE_DISPLAY.yml"), gambleDisplayFile);
        }
        gambleDisplayItem = null;
        SkullConfigSanitizer.SanitizedYaml sanitizedGamble = SkullConfigSanitizer.load(gambleDisplayFile);
        if (sanitizedGamble.loadSucceeded() && sanitizedGamble.strippedHeadOwners().isEmpty()) {
            gambleDisplayItem = sanitizedGamble.config().getItemStack("GAMBLE_DISPLAY");
        }
        if (gambleDisplayItem == null) {
            plugin.getLogger().warning("Error loading gamble display item from file: "
                    + gambleDisplayFile.getAbsolutePath() + "; using the bundled display item.");
            try (InputStreamReader reader = new InputStreamReader(
                    plugin.getResource("GAMBLE_DISPLAY.yml"), StandardCharsets.UTF_8)) {
                SkullConfigSanitizer.SanitizedYaml bundled = SkullConfigSanitizer.loadFromBukkit(reader);
                if (bundled.loadSucceeded()) {
                    gambleDisplayItem = bundled.config().getItemStack("GAMBLE_DISPLAY");
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Unable to load the bundled gamble display item: " + e.getMessage());
            }
        }
        if (gambleDisplayItem == null) {
            gambleDisplayItem = new ItemStack(Material.DIAMOND);
        }

        currencyName = config.getString("currency.name");
        currencyFormat = config.getString("currency.format");

        enabledContainers = new ArrayList<>();
        for (String materialString : config.getStringList("enabledContainers")) {
            Material material = enumConstantCaseInsensitive(Material.class, materialString);
            if (material != null) {
                enabledContainers.add(material);
            }
        }

        inverseComboShops = config.getBoolean("inverseComboShops");

        creationCost = config.getDouble("creationCost");
        destructionCost = config.getDouble("destructionCost");
        teleportCost = config.getDouble("teleportCost");
        teleportCooldown = config.getDouble("teleportCooldown");
        returnCreationCost = config.getBoolean("returnCreationCost");
        allowPartialSales = config.getBoolean("allowPartialSales");

        itemListType = enumConstantCaseInsensitive(
                ItemListType.class, config.getString("itemList"), ItemListType.NONE);

        worldBlackList = config.getStringList("worldBlacklist");
        for (String world : config.getStringList("worldBlacklist")) {
            worldBlackList.add(world);
        }

        clickTypeActionMap = new HashMap<>();
        clickTypeActionMap.put(
                enumConstantCaseInsensitive(com.theflood424k.shoprevanced.util.ShopClickType.class, config.getString("actionMappings.transactWithShop")),
                com.theflood424k.shoprevanced.util.ShopAction.TRANSACT);
        clickTypeActionMap.put(
                enumConstantCaseInsensitive(com.theflood424k.shoprevanced.util.ShopClickType.class, config.getString("actionMappings.transactWithShopFullStack")),
                com.theflood424k.shoprevanced.util.ShopAction.TRANSACT_FULLSTACK);
        clickTypeActionMap.put(
                enumConstantCaseInsensitive(com.theflood424k.shoprevanced.util.ShopClickType.class, config.getString("actionMappings.viewShopDetails")),
                com.theflood424k.shoprevanced.util.ShopAction.VIEW_DETAILS);
        clickTypeActionMap.put(
                enumConstantCaseInsensitive(com.theflood424k.shoprevanced.util.ShopClickType.class, config.getString("actionMappings.cycleShopDisplay")),
                com.theflood424k.shoprevanced.util.ShopAction.CYCLE_DISPLAY);

        // Load ShopRevanced display optimization settings
        displayProcessInterval = config.getDouble("displayProcessInterval");
        displayMovementThreshold = config.getDouble("displayMovementThreshold");
        maxShopDisplayDistance = config.getDouble("maxShopDisplayDistance");
        shopSearchRadius = config.getInt("shopSearchRadius");
        displayBatchSize = config.getInt("displayBatchSize", 10);
        displayBatchDelay = config.getInt("displayBatchDelay", 2);
    }

    /**
     * Runs legacy config migrations on {@code config.yml}.
     */
    private void runConfigMigrations(File configFile) throws IOException {
        YamlConfiguration oldConfig = SkullConfigSanitizer.load(configFile).config();

        // v1.10.0
        // Check if offlinePurchaseNotifications.enabled is a new value
        // One time update if the Offline Purchase Notifications feature is being started up for the very first time
        // Previous default OFF, new default FILE
        if (oldConfig.get("offlinePurchaseNotifications") == null && oldConfig.getString("logging.type").equals("OFF")) {
            plugin.getLogger().info("Config default update: v1.10.0(+) is being run for the first time, setting logging type to FILE from old default OFF");
            oldConfig.set("logging.type", "FILE");
            oldConfig.save(configFile);
        }

        // v1.10.2
        // Migrate old hookWorldGuard to new worldGuard.requireAllowShopFlag structure
        if (oldConfig.get("hookWorldGuard") != null && oldConfig.get("worldGuard.requireAllowShopFlag") == null) {
            boolean oldValue = oldConfig.getBoolean("hookWorldGuard");
            plugin.getLogger().info("Config migration: moving 'hookWorldGuard' to 'worldGuard.requireAllowShopFlag'");
            oldConfig.set("worldGuard.requireAllowShopFlag", oldValue);
            oldConfig.set("hookWorldGuard", null); // remove old key
            oldConfig.save(configFile);
        }
    }

    // ========================================================================
    // WorldGuard / Arclight detection
    // ========================================================================

    /**
     * Resolves WorldGuard existence and integration state. Called during {@code onEnable}.
     * Returns true if WorldGuard is installed AND integration is enabled.
     */
    public boolean resolveWorldGuard() {
        boolean worldGuardDetected = plugin.getServer().getPluginManager().getPlugin("WorldGuard") != null;
        worldGuardExists = worldGuardDetected && worldGuardIntegrationEnabled;

        if (worldGuardExists) {
            worldGuardConfig = new WorldGuardConfig(config);
        } else {
            worldGuardConfig = null;
        }

        return worldGuardExists;
    }

    /**
     * Resolves Arclight existence. Called during {@code onEnable}.
     */
    public boolean resolveArclight() {
        boolean arclightDetected = plugin.getServer().getPluginManager().getPlugin("Arclight") != null;
        boolean arclightIntegrationEnabled = config.getBoolean("arclight.enabled", true);

        if (arclightDetected) {
            if (arclightIntegrationEnabled) {
                arclightExists = true;
            } else {
                arclightExists = false;
            }
        } else {
            arclightExists = false;
        }

        return arclightExists != null && arclightExists;
    }

    // ========================================================================
    // Accessors (getters)
    // ========================================================================

    /** Raw {@code config.yml} contents backing most shop settings. @return the YAML configuration last loaded by {@link #reloadConfig()} */
    public YamlConfiguration getConfig() {
        return config;
    }

    /** Raw {@code chatConfig.yml} contents backing player-facing message templates. @return the YAML configuration last loaded by {@link #reloadConfig()} */
    public YamlConfiguration getChatConfig() {
        return chatConfig;
    }

    /** Raw {@code signConfig.yml} contents backing shop sign formatting. @return the YAML configuration last loaded by {@link #reloadConfig()} */
    public YamlConfiguration getSignConfig() {
        return signConfig;
    }

    /** Raw {@code displayConfig.yml} contents backing display entity formatting. @return the YAML configuration last loaded by {@link #reloadConfig()} */
    public YamlConfiguration getDisplayConfig() {
        return displayConfig;
    }

    /** File handle for {@code config.yml} in the plugin data folder, created by {@link #loadConfigs()}. @return the backing file, or {@code null} before loading */
    public File getConfigFile() {
        return configFile;
    }

    /** File handle for {@code chatConfig.yml} in the plugin data folder, created by {@link #loadConfigs()}. @return the backing file, or {@code null} before loading */
    public File getChatConfigFile() {
        return chatConfigFile;
    }

    /** File handle for {@code signConfig.yml} in the plugin data folder, created by {@link #loadConfigs()}. @return the backing file, or {@code null} before loading */
    public File getSignConfigFile() {
        return signConfigFile;
    }

    /** File handle for {@code displayConfig.yml} in the plugin data folder, created by {@link #loadConfigs()}. @return the backing file, or {@code null} before loading */
    public File getDisplayConfigFile() {
        return displayConfigFile;
    }

    /** Whether permission checks ({@code usePermissions}) gate shop use, creation, and admin actions instead of op status alone. @return the configured value */
    public boolean usePerms() {
        return usePerms;
    }

    /** Whether the plugin should check for newer releases ({@code checkUpdates}). @return the configured value */
    public boolean checkUpdates() {
        return checkUpdates;
    }

    /** Whether the inventory GUI is enabled ({@code enableGUI}); the base command opens the GUI home window when true. @return the configured value */
    public boolean useGUI() {
        return enableGUI;
    }

    /**
     * Parsed WorldGuard settings ({@code worldGuard.*}), built by {@link #resolveWorldGuard()}
     * only when the WorldGuard plugin is present and the integration is enabled.
     *
     * @return the configuration, or {@code null} when the integration is inactive
     */
    public WorldGuardConfig getWorldGuardConfig() {
        return worldGuardConfig;
    }

    /**
     * Whether WorldGuard protection is actively hooked, i.e. the plugin is installed and
     * {@code worldGuard.enabled} is set; resolved by {@link #resolveWorldGuard()}.
     *
     * @return {@code true} when shop interactions should consult WorldGuard
     */
    public boolean worldGuardExists() {
        return worldGuardExists;
    }

    /** Raw {@code worldGuard.enabled} flag; runtime plugin detection happens separately in {@link #resolveWorldGuard()}. @return the configured value */
    public boolean isWorldGuardIntegrationEnabled() {
        return worldGuardIntegrationEnabled;
    }

    /** Raw {@code lwc.enabled} flag for LWC protection checks. @return the configured value */
    public boolean isLwcIntegrationEnabled() {
        return lwcIntegrationEnabled;
    }

    /** Raw {@code bentoBox.enabled} flag for BentoBox island protection checks. @return the configured value */
    public boolean isBentoBoxIntegrationEnabled() {
        return bentoBoxIntegrationEnabled;
    }

    /** Raw {@code advancedRegionMarket.enabled} flag for AdvancedRegionMarket region checks. @return the configured value */
    public boolean isAdvancedRegionMarketIntegrationEnabled() {
        return advancedRegionMarketIntegrationEnabled;
    }

    /** Raw {@code plotSquared.enabled} flag for PlotSquared region checks. @return the configured value */
    public boolean isPlotSquaredIntegrationEnabled() {
        return plotSquaredIntegrationEnabled;
    }

    /** Whether container access checks are delegated to Bolt trust lists ({@code bolt.trustIntegration.enabled}). @return the configured value */
    public boolean isBoltTrustIntegrationEnabled() {
        return boltTrustIntegrationEnabled;
    }

    /** Whether container access checks are delegated to BlockProt trust settings ({@code blockProt.trustIntegration.enabled}). @return the configured value */
    public boolean isBlockProtTrustIntegrationEnabled() {
        return blockProtTrustIntegrationEnabled;
    }

    /** Whether container access checks are delegated to CashierLock trust settings ({@code cashierLock.trustIntegration.enabled}). @return the configured value */
    public boolean isCashierLockTrustIntegrationEnabled() {
        return cashierLockTrustIntegrationEnabled;
    }

    /** Raw {@code griefprevention.enabled} flag for GriefPrevention claim checks. @return the configured value */
    public boolean isGriefPreventionIntegrationEnabled() {
        return griefPreventionIntegrationEnabled;
    }

    /** Raw {@code geyser.enabled} flag enabling Bedrock (Geyser/Floodgate) compatibility behavior. @return the configured value */
    public boolean isGeyserIntegrationEnabled() {
        return geyserIntegrationEnabled;
    }

    /** Whether Towny town and region checks are hooked ({@code hookTowny}). @return the configured value */
    public boolean hookTowny() {
        return hookTowny;
    }

    /** Base command alias registered by the command handler; defaults to {@code shop} when the configured value is null or blank. @return the alias without a leading slash */
    public String getCommandAlias() {
        return commandAlias;
    }

    public com.theflood424k.shoprevanced.display.DisplayType getDisplayType() {
        return displayType;
    }

    public com.theflood424k.shoprevanced.display.DisplayTagOption getDisplayTagOption() {
        return displayTagOption;
    }

    public com.theflood424k.shoprevanced.display.DisplayType[] getDisplayCycle() {
        return displayCycle;
    }

    /** Whether item matching treats differently damaged tools and armor as distinct items ({@code checkItemDurability}). @return the configured value */
    public boolean checkItemDurability() {
        return checkItemDurability;
    }

    /** Whether anvil repair costs are ignored when comparing shop items ({@code ignoreItemRepairCost}). @return the configured value */
    public boolean ignoreItemRepairCost() {
        return ignoreItemRepairCost;
    }

    /** Whether players may pick shop items through creative-mode search during creation and GUI browsing ({@code allowCreativeSelection}). @return the configured value */
    public boolean allowCreativeSelection() {
        return allowCreativeSelection;
    }

    /** Whether a new shop's display falls back to {@code DisplayType.NONE} when the display entity cannot be placed ({@code forceDisplayToNoneIfBlocked}). @return the configured value */
    public boolean forceDisplayToNoneIfBlocked() {
        return forceDisplayToNoneIfBlocked;
    }

    /** Fixed block-light level applied to display entities so signs stay readable in dark areas; {@code 0} keeps natural lighting ({@code displayLightLevel}). @return the configured light level */
    public int getDisplayLightLevel() {
        return displayLightLevel;
    }

    /** Whether item frame shop displays should glow ({@code setGlowingItemFrame}). @return the configured value */
    public boolean getGlowingItemFrame() {
        return setGlowingItemFrame;
    }

    /** Whether shop sign text should glow ({@code setGlowingSignText}). @return the configured value */
    public boolean getGlowingSignText() {
        return setGlowingSignText;
    }

    /**
     * Price abbreviations from {@code priceSuffixes.*}, mapped from value threshold to
     * suffix text (for example {@code 1000.0 => "k"}).
     *
     * @return ordered map consulted via {@code floorEntry} so a price of {@code 5000} renders as {@code 5k}
     */
    public NavigableMap<Double, String> getPriceSuffixes() {
        return priceSuffixes;
    }

    /** Smallest price that gets abbreviated; lower values print as plain decimals ({@code priceSuffixes.minimumValue}). @return the threshold, or {@code null} when the key is absent */
    public Double getPriceSuffixMinimumValue() {
        return priceSuffixMinimumValue;
    }

    /** Whether players must sneak to break their own shop ({@code destroyShopRequiresSneak}). @return the configured value */
    public boolean getDestroyShopRequiresSneak() {
        return destroyShopRequiresSneak;
    }

    /** Hours a player may stay offline before their shops are auto-removed; {@code 0} disables cleanup ({@code deletePlayerShopsAfterXHoursOffline}). @return the configured value */
    public int getHoursOfflineToRemoveShops() {
        return hoursOfflineToRemoveShops;
    }

    /** Whether transaction feedback plays sounds at the shop sign ({@code playSounds}). @return the configured value */
    public boolean playSounds() {
        return playSounds;
    }

    /** Whether transaction feedback plays block particle effects at the shop chest ({@code playEffects}). @return the configured value */
    public boolean playEffects() {
        return playEffects;
    }

    /** Whether shops may be created by placing a pre-written sign ({@code creationMethod.placeSign}). @return the configured value */
    public boolean getAllowCreationMethodSign() {
        return allowCreateMethodSign;
    }

    /** Whether shops may be created by hitting a chest with the shop item ({@code creationMethod.hitChest}). @return the configured value */
    public boolean getAllowCreationMethodChest() {
        return allowCreateMethodChest;
    }

    /** Seconds before an unfinished shop creation attempt is cancelled ({@code shopCreationTimeout}). @return the timeout in seconds */
    public int getShopCreationTimeout() {
        return shopCreationTimeout;
    }

    /** Display item shown for gamble shops, loaded from {@code Data/gambleDisplayItem.yml} with a diamond fallback. @return the display item, never {@code null} once {@link #reloadConfig()} has run */
    public ItemStack getGambleDisplayItem() {
        return gambleDisplayItem;
    }

    /** Item used as currency for item-based economies, loaded from {@code Data/itemCurrency.yml} (default emerald) with its amount forced to 1. @return the currency item */
    public ItemStack getItemCurrency() {
        return itemCurrency;
    }

    /**
     * Returns the owner whose complete profile must be restored before the configured head can
     * be used as currency, or {@code null} for a complete or non-player-head currency.
     *
     * @return the deferred currency profile owner
     */
    public java.util.UUID getItemCurrencyHeadOwner() {
        return itemCurrencyHeadOwner;
    }

    /** Active currency backend from {@code currency.type} (vault, item, or experience); parse failures fall back to item. @return the configured {@code CurrencyType} */
    public CurrencyType getCurrencyType() {
        return currencyType;
    }

    /** Human-readable currency name from {@code currency.name}, shown in command output and messages. @return the configured name */
    public String getCurrencyName() {
        return currencyName;
    }

    /** Rendering pattern from {@code currency.format} applied when formatting currency amounts. @return the configured pattern */
    public String getCurrencyFormat() {
        return currencyFormat;
    }

    /** Whether vault currency amounts may be fractional; only read when the currency type is vault ({@code allowFractionalCurrency}). @return the configured value */
    public boolean getAllowFractionalCurrency() {
        return allowFractionalCurrency;
    }

    /** Materials that may host a shop chest ({@code enabledContainers}); unrecognized names are skipped at load. @return the allowed container materials */
    public List<Material> getEnabledContainers() {
        return enabledContainers;
    }

    /** Whether the two sides of a combo shop sign swap their buy and sell roles ({@code inverseComboShops}). @return the configured value */
    public boolean inverseComboShops() {
        return inverseComboShops;
    }

    /** Economy fee charged to create a shop ({@code creationCost}). @return the cost in the active currency */
    public double getCreationCost() {
        return creationCost;
    }

    /** Economy fee charged to remove a shop ({@code destructionCost}). @return the cost in the active currency */
    public double getDestructionCost() {
        return destructionCost;
    }

    /** Economy fee charged to teleport to a shop ({@code teleportCost}). @return the cost in the active currency */
    public double getTeleportCost() {
        return teleportCost;
    }

    /** Seconds a player must wait between shop teleports, enforced by the teleport listener ({@code teleportCooldown}). @return the cooldown in seconds */
    public double getTeleportCooldown() {
        return teleportCooldown;
    }

    /** Whether the creation fee is refunded when a shop is destroyed ({@code returnCreationCost}). @return the configured value */
    public boolean returnCreationCost() {
        return returnCreationCost;
    }

    /** Whether trades may complete with less than the offered amount when stock runs out ({@code allowPartialSales}). @return the configured value */
    public boolean getAllowPartialSales() {
        return allowPartialSales;
    }

    /** Percentage of each transaction kept as server tax ({@code taxPercent}). @return the rate from 0 to 100 */
    public double getTaxPercent() {
        return taxPercent;
    }

    /** Whether owners are notified of sales made while they are offline; auto-disabled when database logging is set to {@code OFF} ({@code offlinePurchaseNotifications.enabled}). @return the effective value */
    public boolean offlinePurchaseNotificationsEnabled() {
        return offlinePurchaseNotificationsEnabled;
    }

    /** Whether shop items are filtered by a configured allow list or deny list ({@code itemList}); parse failures fall back to none. @return the configured {@code ItemListType} */
    public ItemListType getItemListType() {
        return itemListType;
    }

    /** World names where shop creation is refused unless the player is an operator ({@code worldBlacklist}). @return the configured world names */
    public List<String> getWorldBlacklist() {
        return worldBlackList;
    }

    public Map<com.theflood424k.shoprevanced.util.ShopClickType, com.theflood424k.shoprevanced.util.ShopAction> getClickTypeActionMap() {
        return clickTypeActionMap;
    }

    public com.theflood424k.shoprevanced.util.ShopAction getShopAction(com.theflood424k.shoprevanced.util.ShopClickType shopClickType) {
        return clickTypeActionMap.get(shopClickType);
    }

    /** Persistent data key storing a shop's sign location string on GUI items and shop containers. @return the plugin-scoped {@code signLocation} key */
    public NamespacedKey getSignLocationNameSpacedKey() {
        return signLocationNameSpacedKey;
    }

    /** Persistent data key storing a shop owner's UUID string on GUI items and shop containers. @return the plugin-scoped {@code playerUUID} key */
    public NamespacedKey getPlayerUUIDNameSpacedKey() {
        return playerUUIDNameSpacedKey;
    }

    /** Interval between shop display update passes ({@code displayProcessInterval}); validated as strictly positive. @return the configured interval */
    public double getDisplayProcessInterval() {
        return displayProcessInterval;
    }

    /** Minimum distance a player must move before nearby displays are re-evaluated ({@code displayMovementThreshold}). @return the threshold in blocks */
    public double getDisplayMovementThreshold() {
        return displayMovementThreshold;
    }

    /** Maximum distance from a shop at which its display is shown ({@code maxShopDisplayDistance}). @return the distance in blocks */
    public double getMaxShopDisplayDistance() {
        return maxShopDisplayDistance;
    }

    /** Radius used when searching for shops around a position ({@code shopSearchRadius}). @return the radius in blocks */
    public int getShopSearchRadius() {
        return shopSearchRadius;
    }

    /** Number of displays processed per update batch ({@code displayBatchSize}, default 10). @return the batch size */
    public int getDisplayBatchSize() {
        return displayBatchSize;
    }

    /** Delay between display update batches ({@code displayBatchDelay}, default 2). @return the configured delay */
    public int getDisplayBatchDelay() {
        return displayBatchDelay;
    }

    /**
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link com.theflood424k.shoprevanced.debug.DebugBridge#get()} instead.
     * @return whether players may use their own shops
     */
    @Deprecated
    public boolean getDebug_allowUseOwnShop() {
        return DebugBridge.get().allowUseOwnShop();
    }

    /**
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link com.theflood424k.shoprevanced.debug.DebugBridge#get()} instead.
     * @return whether verbose transaction diagnostics are enabled
     */
    @Deprecated
    public boolean getDebug_transactionDebugLogs() {
        return DebugBridge.get().transactionDebugLogs();
    }

    /**
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link com.theflood424k.shoprevanced.debug.DebugBridge#get()} instead.
     * @return the shop creation cooldown in milliseconds
     */
    @Deprecated
    public int getDebug_shopCreateCooldown() {
        return DebugBridge.get().shopCreateCooldown();
    }

    /**
     * @deprecated debug settings moved to the Shop-Debug module; use
     *             {@link com.theflood424k.shoprevanced.debug.DebugBridge#get()} instead.
     * @return whether every shop is force-resaved after loading
     */
    @Deprecated
    public boolean getDebug_forceResaveAll() {
        return DebugBridge.get().forceResaveAll();
    }

    /**
     * Whether the Arclight server implementation is detected and {@code arclight.enabled}
     * is set; resolved by {@link #resolveArclight()}.
     *
     * @return {@code true} when Arclight-specific behavior should be applied
     */
    public boolean arclightExists() {
        return arclightExists != null && arclightExists;
    }

    // ========================================================================
    // Economy lifecycle
    // ========================================================================

    /**
     * Sets up the Vault economy connection (supports both Vault and VaultUnlocked).
     * VaultUnlocked registers its Bukkit plugin as "Vault". Retain the legacy name for older installs.
     */
    public boolean setupEconomy() {
        var vaultPlugin = plugin.getServer().getPluginManager().getPlugin("Vault");
        var vaultUnlockedPlugin = plugin.getServer().getPluginManager().getPlugin("VaultUnlocked");
        if (vaultPlugin == null && vaultUnlockedPlugin == null) {
            return false;
        }
        var providerName = vaultUnlockedPlugin != null ? "VaultUnlocked" : "Vault";
        plugin.getLogger().notice(providerName + " is installed, creating Vault integration for Economy support");
        org.bukkit.plugin.RegisteredServiceProvider<Economy> rsp = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return false;
        }
        econ = rsp.getProvider();
        return econ != null;
    }

    /**
     * Returns the economy provider, setting it up lazily if needed.
     */
    public Economy getEconomy() {
        if (econ == null) {
            setupEconomy();
        }
        return econ;
    }

    // ========================================================================
    // Mutators (setters that persist to file)
    // ========================================================================

    /**
     * Sets the item currency and persists it to {@code Data/itemCurrency.yml}.
     */
    public void setItemCurrency(ItemStack itemCurrency) {
        ItemStack normalized = itemCurrency == null ? null : itemCurrency.clone();
        UUID pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        this.itemCurrency = normalized;
        this.itemCurrencyHeadOwner = pendingOwner;

        try {
            File fileDirectory = new File(plugin.getDataFolder(), "Data");
            File itemCurrencyFile = new File(fileDirectory, "itemCurrency.yml");
            YamlConfiguration currencyConfig = SkullConfigSanitizer.load(itemCurrencyFile).config();
            currencyConfig.set("item", this.itemCurrency);
            currencyConfig.set("itemHeadOwner", pendingOwner == null ? null : pendingOwner.toString());
            currencyConfig.save(itemCurrencyFile);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Error saving item currency to file: Data/itemCurrency.yml", e);
        }
    }

    /**
     * Sets the gamble display item and persists it to {@code Data/gambleDisplayItem.yml},
     * then triggers a full plugin reload.
     */
    public void setGambleDisplayItem(ItemStack is) {
        ItemStack normalized = is == null ? null : is.clone();
        UUID pendingOwner;
        try {
            pendingOwner = PlayerHeadCache.normalizeRuntimeHead(normalized);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Gamble display was not changed: " + e.getMessage());
            return;
        }
        if (pendingOwner != null) {
            plugin.getLogger().warning("Gamble display was not changed because its player-head profile is unresolved. "
                    + "Use a fully textured head and try again.");
            return;
        }
        this.gambleDisplayItem = normalized;

        try {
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
            plugin.getLogger().log(Level.SEVERE, "Error saving gamble display item to file: Data/gambleDisplayItem.yml", e);
        }
    }

    /**
     * Looks up an enum constant by name, case-insensitively.
     * Returns {@code defaultValue} when no constant matches (case-insensitively).
     *
     * @param <T>          the enum type
     * @param enumType     the enum class
     * @param name         the config value to match against constant names
     * @param defaultValue the fallback when the value does not match any constant
     * @return the matching enum constant, or {@code defaultValue}
     */
    private static <T extends Enum<T>> T enumConstantCaseInsensitive(
            Class<T> enumType, String name, T defaultValue) {
        if (name == null || name.isBlank()) {
            return defaultValue;
        }
        for (T constant : enumType.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(name)) {
                return constant;
            }
        }
        return defaultValue;
    }

    /**
     * Looks up an enum constant by name, case-insensitively.
     * Returns {@code null} when no constant matches (case-insensitively).
     *
     * @param <T>   the enum type
     * @param enumType the enum class
     * @param name  the config value to match against constant names
     * @return the matching enum constant, or {@code null}
     */
    private static <T extends Enum<T>> T enumConstantCaseInsensitive(Class<T> enumType, String name) {
        return enumConstantCaseInsensitive(enumType, name, null);
    }
}

