package com.theflood424k.shoprevanced.integration;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.handler.ShopRevancedHandler;
import com.theflood424k.shoprevanced.util.CurrencyType;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

/**
 * Manages all optional plugin integrations (WorldGuard, LWC, Dynmap, BlueMap, BentoBox,
 * AdvancedRegionMarket, PlotSquared, Bolt, BlockProt, CashierLock, GriefPrevention3D,
 * Geyser/Floodgate, Towny, Arclight, Vault economy).
 *
 * <p>Extracting integration logic from the {@link ShopRevanced} God class reduces its
 * responsibilities and makes each integration independently testable. ShopRevanced delegates
 * integration-related queries to this manager, preserving the existing public API.</p>
 */
public class IntegrationManager {

    private final ShopRevanced plugin;

    // WorldGuard
    private boolean worldGuardExists = false;
    private WorldGuardHook.WorldGuardConfig worldGuardConfig;

    // LWC
    private boolean lwcIntegrationEnabled;
    private LWCHookListener lwcHookListener;

    // Dynmap
    private boolean dynmapEnabled;
    private DynmapHookListener dynmapHookListener;

    // BlueMap
    private boolean bluemapEnabled;
    private BluemapHookListener bluemapHookListener;

    // BentoBox
    private boolean bentoBoxIntegrationEnabled;
    private BentoBoxHookListener bentoBoxHookListener;

    // AdvancedRegionMarket
    private boolean advancedRegionMarketIntegrationEnabled;
    private ARMHookListener armHookListener;

    // PlotSquared
    private boolean plotSquaredIntegrationEnabled;
    private PlotSquaredHookListener plotSquaredHookListener;

    // Bolt trust
    private boolean boltTrustIntegrationEnabled;
    private BoltTrustListener boltTrustListener;

    // BlockProt trust
    private boolean blockProtTrustIntegrationEnabled;
    private BlockProtTrustListener blockProtTrustListener;

    // CashierLock trust
    private boolean cashierLockTrustIntegrationEnabled;
    private CashierLockTrustListener cashierLockTrustListener;

    // GriefPrevention3D
    private boolean griefPreventionIntegrationEnabled;
    private GriefPreventionHookListener griefPreventionHookListener;

    // Geyser/Floodgate
    private boolean geyserIntegrationEnabled;
    private GeyserFloodgateHook geyserFloodgateHook;

    // Towny
    private boolean hookTowny;

    // Arclight
    private boolean arclightExists;

    // Economy (Vault)
    private Economy econ;

    /**
     * Creates the manager bound to the given plugin instance. Integration enable flags are not
     * read here; ShopRevanced pushes them in from the configuration before {@link #initialize()}
     * runs.
     *
     * @param plugin the ShopRevanced plugin this manager belongs to
     */
    public IntegrationManager(ShopRevanced plugin) {
        this.plugin = plugin;
    }

    /**
     * Initializes all integrations: detects installed plugins, reads enabled flags from config,
     * creates hook listeners, and registers event listeners.
     */
    public void initialize() {
        initWorldGuard();
        initTowny();
        initLWC();
        initDynmap();
        initBlueMap();
        initBentoBox();
        initAdvancedRegionMarket();
        initPlotSquared();
        initBoltTrust();
        initBlockProtTrust();
        initCashierLockTrust();
        initGriefPrevention();
        initArclight();
        initGeyserFloodgate();
        initEconomy();
    }

    /**
     * Unregisters all integration event listeners and shuts down the economy provider.
     */
    public void shutdown() {
        if (lwcHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(lwcHookListener);
        }
        if (dynmapHookListener != null) {
            dynmapHookListener.deleteMarkers();
            org.bukkit.event.HandlerList.unregisterAll(dynmapHookListener);
        }
        if (bluemapHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(bluemapHookListener);
        }
        if (bentoBoxHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(bentoBoxHookListener);
        }
        if (armHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(armHookListener);
        }
        if (plotSquaredHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(plotSquaredHookListener);
        }
        if (boltTrustListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(boltTrustListener);
        }
        if (blockProtTrustListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(blockProtTrustListener);
        }
        if (cashierLockTrustListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(cashierLockTrustListener);
        }
        if (griefPreventionHookListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(griefPreventionHookListener);
        }
        if (geyserFloodgateHook != null) {
            org.bukkit.event.HandlerList.unregisterAll(geyserFloodgateHook);
        }
    }

    /* ---------------------------------------------------------------- *
     * WorldGuard                                                       *
     * ---------------------------------------------------------------- */

    /**
     * Logs the WorldGuard integration status. The WorldGuardHook itself is static, so no listener
     * is registered here; this only reports whether WorldGuard was detected and enabled, and
     * summarizes the configured creation/use flag checks.
     */
    private void initWorldGuard() {
        if (plugin.getServer().getPluginManager().getPlugin("WorldGuard") != null) {
            if (worldGuardExists) {
                plugin.getLogger().notice("WorldGuard is installed, WorldGuard integration is enabled");
                if (worldGuardConfig.requireAllowShopFlag) {
                    plugin.getLogger().helpful("WorldGuard `allow-ShopRevanced` flag restriction enabled, Shops can only be created in regions with the `allow-ShopRevanced` flag set!");
                } else {
                    plugin.getLogger().helpful("WorldGuard `allow-ShopRevanced` flag restriction is disabled, if you want to only allow shops in regions with the `allow-ShopRevanced` flag, please set `worldGuard.requireAllowShopFlag` to `true` in `config.yml`");
                }
                plugin.getLogger().helpful("WorldGuard flags that will be checked for ShopRevanced creation: " + worldGuardConfig.createShopFlags.toString());
                plugin.getLogger().helpful("WorldGuard flags that will be checked for ShopRevanced use: " + worldGuardConfig.useShopFlags.toString());
            } else {
                plugin.getLogger().notice("WorldGuard detected, but ShopRevanced WorldGuard integration is disabled via `worldGuard.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * Towny                                                            *
     * ---------------------------------------------------------------- */

    /** Logs that Towny will be respected, but only when Towny is installed and {@code hookTowny} is enabled. */
    private void initTowny() {
        if (plugin.getServer().getPluginManager().getPlugin("Towny") != null && hookTowny) {
            plugin.getLogger().notice("Towny is installed, ShopRevanced will respect Towny!");
        }
    }

    /* ---------------------------------------------------------------- *
     * LWC                                                              *
     * ---------------------------------------------------------------- */

    /**
     * Detects the LWC plugin and, when the integration is enabled in config, creates and registers
     * its hook listener; a detected but disabled integration is only logged.
     */
    private void initLWC() {
        if (plugin.getServer().getPluginManager().getPlugin("LWC") != null) {
            if (lwcIntegrationEnabled) {
                lwcHookListener = new LWCHookListener(plugin);
                plugin.getServer().getPluginManager().registerEvents(lwcHookListener, plugin);
                plugin.getLogger().notice("LWC is installed, enabling LWC integration");
            } else {
                plugin.getLogger().notice("LWC detected, but ShopRevanced LWC integration is disabled via `lwc.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * Dynmap                                                           *
     * ---------------------------------------------------------------- */

    /**
     * Detects the Dynmap plugin and, when enabled in config, creates and registers its hook
     * listener so shop changes update Dynmap markers.
     */
    private void initDynmap() {
        if (plugin.getServer().getPluginManager().getPlugin("dynmap") != null && dynmapEnabled) {
            dynmapHookListener = new DynmapHookListener(plugin);
            plugin.getServer().getPluginManager().registerEvents(dynmapHookListener, plugin);
            plugin.getLogger().notice("Dynmap is installed, creating Dynmap listener");
        }
    }

    /* ---------------------------------------------------------------- *
     * BlueMap                                                          *
     * ---------------------------------------------------------------- */

    /**
     * Detects the BlueMap plugin and, when enabled in config, polls {@code BlueMapAPI} on a timer
     * until the API becomes available, then creates and registers its hook listener and reloads
     * the existing shop markers. The timer cancels itself once the listener is registered.
     */
    private void initBlueMap() {
        if (plugin.getServer().getPluginManager().getPlugin("BlueMap") != null && bluemapEnabled) {
            plugin.getLogger().notice("BlueMap is installed, starting BlueMap integration");
            plugin.getFoliaLib().getScheduler().runTimer(task -> {
                de.bluecolored.bluemap.api.BlueMapAPI.getInstance().ifPresent(api -> {
                    plugin.getLogger().debug("BlueMap is ready, creating BlueMap listener");
                    bluemapHookListener = new BluemapHookListener(plugin);
                    plugin.getServer().getPluginManager().registerEvents(bluemapHookListener, plugin);
                    bluemapHookListener.reloadMarkers(plugin.getShopRevancedHandler());
                    plugin.getFoliaLib().getScheduler().cancelTask(task);
                });
            }, 20, 20);
        }
    }

    /* ---------------------------------------------------------------- *
     * BentoBox                                                         *
     * ---------------------------------------------------------------- */

    /**
     * Detects the BentoBox plugin and, when the integration is enabled in config, creates and
     * registers its hook listener; a detected but disabled integration is only logged.
     */
    private void initBentoBox() {
        if (plugin.getServer().getPluginManager().getPlugin("BentoBox") != null) {
            if (bentoBoxIntegrationEnabled) {
                bentoBoxHookListener = new BentoBoxHookListener(plugin);
                plugin.getServer().getPluginManager().registerEvents(bentoBoxHookListener, plugin);
                plugin.getLogger().notice("BentoBox is installed, enabling BentoBox integration");
            } else {
                plugin.getLogger().notice("BentoBox detected, but ShopRevanced BentoBox integration is disabled via `bentoBox.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * AdvancedRegionMarket                                             *
     * ---------------------------------------------------------------- */

    /**
     * Detects the AdvancedRegionMarket plugin and, when the integration is enabled in config,
     * creates and registers its hook listener so shop signs follow sold regions.
     */
    private void initAdvancedRegionMarket() {
        if (plugin.getServer().getPluginManager().getPlugin("AdvancedRegionMarket") != null) {
            if (advancedRegionMarketIntegrationEnabled) {
                armHookListener = new ARMHookListener(plugin);
                plugin.getServer().getPluginManager().registerEvents(armHookListener, plugin);
                plugin.getLogger().notice("AdvancedRegionMarket is installed, enabling AdvancedRegionMarket integration");
            } else {
                plugin.getLogger().notice("AdvancedRegionMarket detected, but ShopRevanced AdvancedRegionMarket integration is disabled via `advancedRegionMarket.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * PlotSquared                                                      *
     * ---------------------------------------------------------------- */

    /**
     * Detects the PlotSquared plugin and, when the integration is enabled in config, creates and
     * registers its hook listener so shop signs follow plot ownership.
     */
    private void initPlotSquared() {
        if (plugin.getServer().getPluginManager().getPlugin("PlotSquared") != null) {
            if (plotSquaredIntegrationEnabled) {
                plotSquaredHookListener = new PlotSquaredHookListener(plugin);
                plugin.getServer().getPluginManager().registerEvents(plotSquaredHookListener, plugin);
                plugin.getLogger().notice("PlotSquared is installed, enabling PlotSquared integration");
            } else {
                plugin.getLogger().notice("PlotSquared detected, but ShopRevanced PlotSquared integration is disabled via `plotSquared.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * Bolt trust                                                       *
     * ---------------------------------------------------------------- */

    /**
     * Detects the Bolt plugin and, when the trust integration is enabled in config, creates and
     * registers its listener so Bolt-locked containers can be opened by shop users. Failures to
     * enable the integration are logged and do not disable the plugin.
     */
    private void initBoltTrust() {
        if (plugin.getServer().getPluginManager().getPlugin("Bolt") != null) {
            if (boltTrustIntegrationEnabled) {
                try {
                    boltTrustListener = new BoltTrustListener();
                    plugin.getServer().getPluginManager().registerEvents(boltTrustListener, plugin);
                    plugin.getLogger().notice("Bolt is installed, enabling trust integration for opening ShopRevanced containers");
                } catch (Exception e) {
                    plugin.getLogger().warning("Bolt detected but could not enable trust integration: " + e.getMessage());
                }
            } else {
                plugin.getLogger().notice("Bolt detected, but ShopRevanced Bolt trust integration is disabled via `bolt.trustIntegration.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * BlockProt trust                                                  *
     * ---------------------------------------------------------------- */

    /**
     * Detects the BlockProt plugin and, when the trust integration is enabled in config, creates
     * and registers its listener so BlockProt-protected containers can be opened by shop users.
     * Failures to enable the integration are logged and do not disable the plugin.
     */
    private void initBlockProtTrust() {
        if (plugin.getServer().getPluginManager().getPlugin("BlockProt") != null) {
            if (blockProtTrustIntegrationEnabled) {
                try {
                    blockProtTrustListener = new BlockProtTrustListener();
                    plugin.getServer().getPluginManager().registerEvents(blockProtTrustListener, plugin);
                    plugin.getLogger().notice("BlockProt is installed, enabling trust integration for opening ShopRevanced containers");
                } catch (Exception e) {
                    plugin.getLogger().warning("BlockProt detected but could not enable trust integration: " + e.getMessage());
                }
            } else {
                plugin.getLogger().notice("BlockProt detected, but ShopRevanced BlockProt trust integration is disabled via `blockProt.trustIntegration.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * CashierLock trust                                                *
     * ---------------------------------------------------------------- */

    /**
     * Detects the CashierLock plugin and, when the trust integration is enabled in config, creates
     * and registers its listener so CashierLock-protected containers can be opened by shop users.
     * Failures to enable the integration are logged and do not disable the plugin.
     */
    private void initCashierLockTrust() {
        if (plugin.getServer().getPluginManager().getPlugin("CashierLock") != null) {
            if (cashierLockTrustIntegrationEnabled) {
                try {
                    cashierLockTrustListener = new CashierLockTrustListener();
                    plugin.getServer().getPluginManager().registerEvents(cashierLockTrustListener, plugin);
                    plugin.getLogger().notice("CashierLock is installed, enabling trust integration for opening ShopRevanced containers");
                } catch (Exception e) {
                    plugin.getLogger().warning("CashierLock detected but could not enable trust integration: " + e.getMessage());
                }
            } else {
                plugin.getLogger().notice("CashierLock detected, but ShopRevanced CashierLock trust integration is disabled via `cashierLock.trustIntegration.enabled: false`");
            }
        }
    }

    /* ---------------------------------------------------------------- *
     * GriefPrevention3D                                                *
     * ---------------------------------------------------------------- */

    /**
     * Detects the GriefPrevention3D plugin and, when the integration is enabled in config, creates
     * and registers its hook listener so shop access respects grief-prevention claims.
     */
    private void initGriefPrevention() {
        var gpPlugin = plugin.getServer().getPluginManager().getPlugin("GriefPrevention");
        var gp3dPlugin = plugin.getServer().getPluginManager().getPlugin("GriefPrevention3D");
        var gpDetected = gpPlugin != null || gp3dPlugin != null;
        if (!gpDetected) {
            return;
        }
        if (griefPreventionIntegrationEnabled) {
            try {
                griefPreventionHookListener = new GriefPreventionHookListener(plugin);
                plugin.getServer().getPluginManager().registerEvents(griefPreventionHookListener, plugin);
                var providerName = gp3dPlugin != null ? "GriefPrevention3D" : "GriefPrevention";
                plugin.getLogger().notice(providerName + " is installed, enabling grief prevention integration");
            } catch (NoClassDefFoundError | NoSuchMethodError e) {
                plugin.getLogger().warning("GriefPrevention detected but ShopRevanced cannot load standard GriefPrevention classes (" + e.getMessage() + "). GP3d may require a dedicated integration module.");
            }
        } else {
            var providerName = gp3dPlugin != null ? "GriefPrevention3D" : "GriefPrevention";
            plugin.getLogger().notice(providerName + " detected, but ShopRevanced GriefPrevention integration is disabled via `griefprevention.enabled: false`");
        }
    }

    /* ---------------------------------------------------------------- *
     * Arclight                                                         *
     * ---------------------------------------------------------------- */

    /**
     * Detects the Arclight plugin and records whether its claimed-area support should be respected
     * during shop creation, combining plugin presence with the {@code arclight.enabled} config flag
     * (defaulting to enabled).
     */
    private void initArclight() {
        boolean arclightDetected = plugin.getServer().getPluginManager().getPlugin("Arclight") != null;
        boolean arclightIntegrationEnabled = plugin.getConfig().getBoolean("arclight.enabled", true);
        if (arclightDetected) {
            if (arclightIntegrationEnabled) {
                plugin.getLogger().notice("Arclight detected, ShopRevanced will respect Arclight claimed areas during ShopRevanced creation!");
                this.arclightExists = true;
            } else {
                this.arclightExists = false;
                plugin.getLogger().notice("Arclight detected, but ShopRevanced Arclight integration is disabled via `arclight.enabled: false`");
            }
        } else {
            this.arclightExists = false;
        }
    }

    /* ---------------------------------------------------------------- *
     * Geyser / Floodgate                                               *
     * ---------------------------------------------------------------- */

    /**
     * Detects the Geyser-Spigot or Floodgate plugin and, when enabled in config, creates and
     * registers its hook for Bedrock player compatibility. Failures to enable the hook are logged
     * and do not disable the plugin.
     */
    private void initGeyserFloodgate() {
        var pluginManager = plugin.getServer().getPluginManager();
        var geyserPlugin = pluginManager.getPlugin("Geyser-Spigot");
        var floodgatePlugin = pluginManager.getPlugin("Floodgate");
        if (geyserPlugin == null && floodgatePlugin == null) {
            return;
        }
        if (!GeyserFloodgateHook.isApiAvailable()) {
            plugin.getLogger().notice("GeyserMC/Floodgate plugin detected but Geyser/Floodgate API classes are unavailable; Bedrock player compatibility is disabled.");
            return;
        }
        if (geyserIntegrationEnabled) {
            try {
                geyserFloodgateHook = new GeyserFloodgateHook(plugin);
                pluginManager.registerEvents(geyserFloodgateHook, plugin);
                plugin.getLogger().notice("GeyserMC/Floodgate detected, enabling Bedrock player compatibility");
            } catch (Exception e) {
                plugin.getLogger().warning("GeyserMC/Floodgate detected but could not enable compatibility: " + e.getMessage());
            }
        } else {
            plugin.getLogger().notice("GeyserMC/Floodgate detected, but ShopRevanced Geyser integration is disabled via `geyser.enabled: false`");
        }
    }

    /* ---------------------------------------------------------------- *
     * Economy (Vault)                                                  *
     * ---------------------------------------------------------------- */

    /**
     * Wires up the configured currency. For Vault currency it resolves the VaultUnlocked economy
     * provider, disabling the plugin when none can be found; for item currency it validates the
     * configured {@code itemCurrencyID} and disables the plugin when it is invalid.
     */
    private void initEconomy() {
        if (plugin.getConfigManager().getCurrencyType() == CurrencyType.VAULT) {
            if (setupEconomy()) {
                var providerName = plugin.getServer().getPluginManager().getPlugin("VaultUnlocked") != null ? "VaultUnlocked" : "Vault";
                plugin.getLogger().info("Shops will use the " + providerName + " economy (" + plugin.getConfigManager().getCurrencyName() + ") as currency on the server.");
            } else {
                plugin.getLogger().severe("Unable to connect to Vault Economy! Are both Vault AND an Economy plugin installed?");
                plugin.getLogger().severe("Plugin Disabled: Invalid configuration value `currency.type` in config.yml. If you do not wish to use Vault with ShopRevanced, set `currency.type` to `ITEM`.");
                plugin.getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
        } else {
            if (plugin.getConfigManager().getItemCurrency() == null) {
                plugin.getLogger().severe("Plugin Disabled: Invalid value for `itemCurrencyID` in `config.yml`");
                plugin.getServer().getPluginManager().disablePlugin(plugin);
                return;
            }
            plugin.getLogger().info("Shops will use "
                    + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(plugin.getItemNameUtil().getName(plugin.getConfigManager().getItemCurrency()))
                    + "(s) as the currency on the server.");
        }
    }

    /**
     * Resolves the VaultUnlocked economy provider from the Bukkit services registry and stores it
     * for later use.
     *
     * @return {@code true} if the VaultUnlocked plugin is installed and registered an economy
     *         provider; {@code false} otherwise, leaving the stored provider {@code null}
     */
    private boolean setupEconomy() {
        boolean connected = plugin.getConfigManager().setupEconomy();
        econ = connected ? plugin.getConfigManager().getEconomy() : null;
        return connected;
    }

    /* ---------------------------------------------------------------- *
     * Getters                                                          *
     * ---------------------------------------------------------------- */

    /** Returns whether the WorldGuard integration is active, meaning the plugin was detected and enabled in config. */
    public boolean isWorldGuardIntegrationEnabled() {
        return worldGuardExists;
    }

    /** Returns whether WorldGuard was detected and enabled; used as a cheap guard before running WorldGuard flag checks. */
    public boolean worldGuardExists() {
        return worldGuardExists;
    }

    public WorldGuardHook.WorldGuardConfig getWorldGuardConfig() {
        return worldGuardConfig;
    }

    /** Returns whether the LWC integration is enabled in {@code config.yml}, independently of whether the LWC plugin is installed. */
    public boolean isLwcIntegrationEnabled() {
        return lwcIntegrationEnabled;
    }

    /** Returns whether the BentoBox integration is enabled in {@code config.yml}, independently of whether BentoBox is installed. */
    public boolean isBentoBoxIntegrationEnabled() {
        return bentoBoxIntegrationEnabled;
    }

    /** Returns whether the AdvancedRegionMarket integration is enabled in {@code config.yml}, independently of whether the plugin is installed. */
    public boolean isAdvancedRegionMarketIntegrationEnabled() {
        return advancedRegionMarketIntegrationEnabled;
    }

    /** Returns whether the PlotSquared integration is enabled in {@code config.yml}, independently of whether the plugin is installed. */
    public boolean isPlotSquaredIntegrationEnabled() {
        return plotSquaredIntegrationEnabled;
    }

    /** Returns whether the Bolt trust integration is enabled in {@code config.yml}, independently of whether Bolt is installed. */
    public boolean isBoltTrustIntegrationEnabled() {
        return boltTrustIntegrationEnabled;
    }

    /** Returns whether the BlockProt trust integration is enabled in {@code config.yml}, independently of whether BlockProt is installed. */
    public boolean isBlockProtTrustIntegrationEnabled() {
        return blockProtTrustIntegrationEnabled;
    }

    /** Returns whether the CashierLock trust integration is enabled in {@code config.yml}, independently of whether CashierLock is installed. */
    public boolean isCashierLockTrustIntegrationEnabled() {
        return cashierLockTrustIntegrationEnabled;
    }

    /** Returns whether the GriefPrevention3D integration is enabled in {@code config.yml}, independently of whether the plugin is installed. */
    public boolean isGriefPreventionIntegrationEnabled() {
        return griefPreventionIntegrationEnabled;
    }

    /** Returns whether the Geyser/Floodgate integration is enabled in {@code config.yml}, independently of whether either plugin is installed. */
    public boolean isGeyserIntegrationEnabled() {
        return geyserIntegrationEnabled;
    }

    /** Returns whether Arclight is installed and its claimed-area support is enabled for shop creation. */
    public boolean arclightExists() {
        return arclightExists;
    }

    /** Returns whether Towny integration is enabled in {@code config.yml}, independently of whether Towny is installed. */
    public boolean hookTowny() {
        return hookTowny;
    }

    /**
     * Returns the Vault economy provider, resolving it lazily via {@code setupEconomy()} on first
     * access if it was not set up during initialization.
     *
     * @return the registered economy provider, or {@code null} when VaultUnlocked is absent or no
     *         provider is registered
     */
    public Economy getEconomy() {
        if (econ == null) {
            setupEconomy();
        }
        return econ;
    }

    /* ---------------------------------------------------------------- *
     * Setters (called by ShopRevanced during config load)              *
     * ---------------------------------------------------------------- */

    /**
     * Sets whether the WorldGuard integration is active; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param worldGuardExists whether WorldGuard was detected and its integration is enabled
     */
    public void setWorldGuardExists(boolean worldGuardExists) {
        this.worldGuardExists = worldGuardExists;
    }

    /**
     * Sets the WorldGuard flag-check settings; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param worldGuardConfig the parsed WorldGuard settings
     */
    public void setWorldGuardConfig(WorldGuardHook.WorldGuardConfig worldGuardConfig) {
        this.worldGuardConfig = worldGuardConfig;
    }

    /**
     * Sets whether the LWC integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param lwcIntegrationEnabled the {@code lwc.enabled} config value
     */
    public void setLwcIntegrationEnabled(boolean lwcIntegrationEnabled) {
        this.lwcIntegrationEnabled = lwcIntegrationEnabled;
    }

    /**
     * Sets whether the BentoBox integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param bentoBoxIntegrationEnabled the {@code bentoBox.enabled} config value
     */
    public void setBentoBoxIntegrationEnabled(boolean bentoBoxIntegrationEnabled) {
        this.bentoBoxIntegrationEnabled = bentoBoxIntegrationEnabled;
    }

    /**
     * Sets whether the AdvancedRegionMarket integration is enabled; called by ShopRevanced while
     * loading {@code config.yml}.
     *
     * @param advancedRegionMarketIntegrationEnabled the {@code advancedRegionMarket.enabled} config value
     */
    public void setAdvancedRegionMarketIntegrationEnabled(boolean advancedRegionMarketIntegrationEnabled) {
        this.advancedRegionMarketIntegrationEnabled = advancedRegionMarketIntegrationEnabled;
    }

    /**
     * Sets whether the PlotSquared integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param plotSquaredIntegrationEnabled the {@code plotSquared.enabled} config value
     */
    public void setPlotSquaredIntegrationEnabled(boolean plotSquaredIntegrationEnabled) {
        this.plotSquaredIntegrationEnabled = plotSquaredIntegrationEnabled;
    }

    /**
     * Sets whether the Bolt trust integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param boltTrustIntegrationEnabled the {@code bolt.trustIntegration.enabled} config value
     */
    public void setBoltTrustIntegrationEnabled(boolean boltTrustIntegrationEnabled) {
        this.boltTrustIntegrationEnabled = boltTrustIntegrationEnabled;
    }

    /**
     * Sets whether the BlockProt trust integration is enabled; called by ShopRevanced while
     * loading {@code config.yml}.
     *
     * @param blockProtTrustIntegrationEnabled the {@code blockProt.trustIntegration.enabled} config value
     */
    public void setBlockProtTrustIntegrationEnabled(boolean blockProtTrustIntegrationEnabled) {
        this.blockProtTrustIntegrationEnabled = blockProtTrustIntegrationEnabled;
    }

    /**
     * Sets whether the CashierLock trust integration is enabled; called by ShopRevanced while
     * loading {@code config.yml}.
     *
     * @param cashierLockTrustIntegrationEnabled the {@code cashierLock.trustIntegration.enabled} config value
     */
    public void setCashierLockTrustIntegrationEnabled(boolean cashierLockTrustIntegrationEnabled) {
        this.cashierLockTrustIntegrationEnabled = cashierLockTrustIntegrationEnabled;
    }

    /**
     * Sets whether the GriefPrevention3D integration is enabled; called by ShopRevanced while
     * loading {@code config.yml}.
     *
     * @param griefPreventionIntegrationEnabled the {@code griefprevention.enabled} config value
     */
    public void setGriefPreventionIntegrationEnabled(boolean griefPreventionIntegrationEnabled) {
        this.griefPreventionIntegrationEnabled = griefPreventionIntegrationEnabled;
    }

    /**
     * Sets whether the Geyser/Floodgate integration is enabled; called by ShopRevanced while
     * loading {@code config.yml}.
     *
     * @param geyserIntegrationEnabled the {@code geyser.enabled} config value
     */
    public void setGeyserIntegrationEnabled(boolean geyserIntegrationEnabled) {
        this.geyserIntegrationEnabled = geyserIntegrationEnabled;
    }

    /**
     * Sets whether Towny integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param hookTowny the {@code hookTowny} config value
     */
    public void setHookTowny(boolean hookTowny) {
        this.hookTowny = hookTowny;
    }

    /**
     * Sets whether the BlueMap integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param bluemapEnabled the {@code bluemap.enabled} config value
     */
    public void setBluemapEnabled(boolean bluemapEnabled) {
        this.bluemapEnabled = bluemapEnabled;
    }

    /**
     * Sets whether the Dynmap integration is enabled; called by ShopRevanced while loading
     * {@code config.yml}.
     *
     * @param dynmapEnabled the {@code dynmap.enabled} config value
     */
    public void setDynmapEnabled(boolean dynmapEnabled) {
        this.dynmapEnabled = dynmapEnabled;
    }

    /**
     * Sets whether Arclight claimed-area support is active; normally set by
     * {@code initArclight()} from plugin detection plus the {@code arclight.enabled} config flag.
     *
     * @param arclightExists whether Arclight is detected and its integration enabled
     */
    public void setArclightExists(boolean arclightExists) {
        this.arclightExists = arclightExists;
    }

    /** Returns the registered LWC hook listener, or {@code null} when LWC is absent or its integration is disabled. */
    public LWCHookListener getLwcHookListener() {
        return lwcHookListener;
    }

    /** Returns the registered Dynmap hook listener, or {@code null} when Dynmap is absent or its integration is disabled. */
    public DynmapHookListener getDynmapHookListener() {
        return dynmapHookListener;
    }

    /** Returns the registered BlueMap hook listener, or {@code null} until the BlueMap API becomes available and the listener is created. */
    public BluemapHookListener getBluemapHookListener() {
        return bluemapHookListener;
    }

    /** Returns the registered BentoBox hook listener, or {@code null} when BentoBox is absent or its integration is disabled. */
    public BentoBoxHookListener getBentoBoxHookListener() {
        return bentoBoxHookListener;
    }

    /** Returns the registered AdvancedRegionMarket hook listener, or {@code null} when the plugin is absent or its integration is disabled. */
    public ARMHookListener getArmHookListener() {
        return armHookListener;
    }

    /** Returns the registered PlotSquared hook listener, or {@code null} when the plugin is absent or its integration is disabled. */
    public PlotSquaredHookListener getPlotSquaredHookListener() {
        return plotSquaredHookListener;
    }

    /** Returns the registered Bolt trust listener, or {@code null} when Bolt is absent or its trust integration is disabled. */
    public BoltTrustListener getBoltTrustListener() {
        return boltTrustListener;
    }

    /** Returns the registered BlockProt trust listener, or {@code null} when BlockProt is absent or its trust integration is disabled. */
    public BlockProtTrustListener getBlockProtTrustListener() {
        return blockProtTrustListener;
    }

    /** Returns the registered CashierLock trust listener, or {@code null} when CashierLock is absent or its trust integration is disabled. */
    public CashierLockTrustListener getCashierLockTrustListener() {
        return cashierLockTrustListener;
    }

    /** Returns the registered GriefPrevention3D hook listener, or {@code null} when the plugin is absent or its integration is disabled. */
    public GriefPreventionHookListener getGriefPreventionHookListener() {
        return griefPreventionHookListener;
    }

    /** Returns the registered Geyser/Floodgate hook, or {@code null} when neither plugin is present or the integration is disabled. */
    public GeyserFloodgateHook getGeyserFloodgateHook() {
        return geyserFloodgateHook;
    }
}
