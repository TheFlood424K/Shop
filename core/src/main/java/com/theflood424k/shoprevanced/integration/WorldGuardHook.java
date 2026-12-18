package com.theflood424k.shoprevanced.integration;

import com.theflood424k.shoprevanced.ShopRevanced;

import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.BooleanFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Soft WorldGuard integration. Registers the {@code allow-ShopRevanced} state flag and evaluates
 * region flag checks to decide whether a player may create or use a shop at a location. All
 * checks tolerate WorldGuard being absent, disabled, or throwing: the creation and use checks
 * fail open (allow), while {@link #isRegionOwner} fails closed (false).
 */
public class WorldGuardHook {

    public static final String PLUGIN_NAME = "WorldGuard";
    // This flag got originally registered by WorldGuard itself, but this is no longer the case. Other plugins are
    // supposed to register it themselves. One such plugin is for example ChestShop. To not rely on other plugins for
    // registering this flag, we will register it ourselves if no other plugin has registered it yet.
    private static final String FLAG_ALLOW_SHOP = "allow-ShopRevanced";

    /**
     * WorldGuard configuration container
     */
    public static class WorldGuardConfig {
        public final boolean requireAllowShopFlag;
        public final FlagCheckConfig createShopFlags;
        public final FlagCheckConfig useShopFlags;

        /**
         * Reads the WorldGuard settings from the loaded plugin configuration.
         *
         * @param config the plugin {@code config.yml}, read under the {@code worldGuard} section
         */
        public WorldGuardConfig(YamlConfiguration config) {
            this.requireAllowShopFlag = config.getBoolean("worldGuard.requireAllowShopFlag", false);
            this.createShopFlags = new FlagCheckConfig(config.getConfigurationSection("worldGuard.createShopFlagChecks"));
            this.useShopFlags = new FlagCheckConfig(config.getConfigurationSection("worldGuard.useShopFlagChecks"));
        }
        /** Returns a debugging representation of the configured WorldGuard flag checks. */
        public String toString() { return "WorldGuardConfig [requireAllowShopFlag=" + requireAllowShopFlag + ", createShopFlags=" + createShopFlags + ", useShopFlags=" + useShopFlags + "]"; }

        /**
         * Ordered flag-check policy for one shop action (creation or use). Flags are evaluated in
         * tiers: a hard allow flag set to ALLOW permits the action immediately, a deny flag set to
         * DENY blocks it, a normal allow flag set to ALLOW permits it, and otherwise the default
         * action decides.
         */
        public static class FlagCheckConfig {
            public final List<String> hardAllowFlags;
            public final List<String> denyFlags;
            public final List<String> allowFlags;
            public final String defaultAction;

            /**
             * Reads the flag names and default action for one shop action.
             *
             * @param config the {@code worldGuard.*FlagChecks} configuration section to read from
             * @throws NullPointerException if {@code config} is {@code null}, which happens when the
             *         parent {@code worldGuard} section is missing from the configuration
             */
            public FlagCheckConfig(ConfigurationSection config) {
                this.hardAllowFlags = config.getStringList("hardAllowFlags");
                this.denyFlags = config.getStringList("denyFlags");
                this.allowFlags = config.getStringList("allowFlags");
                this.defaultAction = config.getString("defaultAction", "DENY");
            }
            /** Returns a debugging representation of this tiered flag-check policy. */
            public String toString() { return "FlagConfig [hardAllowFlags=" + hardAllowFlags + ", denyFlags=" + denyFlags + ", allowFlags=" + allowFlags + ", defaultAction=" + defaultAction + "]"; }
        }
    }

    /** Returns the registered WorldGuard plugin instance, or {@code null} when it is not installed. */
    public static Plugin getPlugin() {
        return Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
    }

    /** Returns whether WorldGuard is installed and currently enabled on the server. */
    public static boolean isPluginEnabled() {
        return Bukkit.getPluginManager().isPluginEnabled(PLUGIN_NAME);
    }

    /**
     * Registers the {@code allow-ShopRevanced} flag with WorldGuard so regions can gate shop
     * creation. WorldGuard only accepts flag registrations before it is enabled, so this must run
     * early in startup; when WorldGuard is not installed it only logs a warning, and any failure
     * while registering is logged instead of propagated.
     */
    public static void registerAllowShopFlag() {
        if (getPlugin() == null) {
            Bukkit.getLogger().log(Level.WARNING, "[ShopRevanced] Cannot register WorldGuard flag - WorldGuard is not loaded");
            return;
        }

        try {
            Internal.registerAllowShopFlag(ShopRevanced.getPlugin());
        } catch (Exception | NoClassDefFoundError e) {
            Bukkit.getLogger().log(Level.SEVERE, "[ShopRevanced] Failed to register WorldGuard flag due to unexpected error: " + e.getMessage());
        }
    }

    /**
     * Separate class that is only accessed when WorldGuard is present, avoiding class loading
     * issues (such as {@link NoClassDefFoundError}) when the plugin is absent.
     */
    private static class Internal {
        private static StateFlag allowShopFlag;
        private static BooleanFlag deprecated_boolean_allowShopFlag;
        private static final FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
        private static final Map<String, StateFlag> flagCache = new ConcurrentHashMap<>();

        /**
         * Registers the {@code allow-ShopRevanced} state flag in the WorldGuard registry. If
         * another plugin already registered the name, the existing flag is reused when it is a
         * {@code StateFlag} (or a legacy {@code BooleanFlag}); a conflicting type disables the
         * flag with an error. Registration is verified against the registry afterwards.
         *
         * @param plugin the ShopRevanced plugin instance (currently unused by the registration)
         */
        public static void registerAllowShopFlag(ShopRevanced plugin) {
            Bukkit.getLogger().log(Level.INFO,"[ShopRevanced] Registering WorldGuard flag '" + FLAG_ALLOW_SHOP + "'");
            try {
                // Create a new state flag with the name FLAG_ALLOW_SHOP, defaulting to false
                StateFlag flag = new StateFlag(FLAG_ALLOW_SHOP, false);
                registry.register(flag);
                // only set our field if there was no error
                allowShopFlag = flag;
                Bukkit.getLogger().log(Level.INFO,"[ShopRevanced] Successfully registered WorldGuard flag '" + FLAG_ALLOW_SHOP + "'");
            } catch (FlagConflictException e) {
                // some other plugin registered a flag by the same name already.
                // you can use the existing flag, but this may cause conflicts - be sure to check type
                Flag<?> existing = registry.get(FLAG_ALLOW_SHOP);
                if (existing instanceof StateFlag) {
                    allowShopFlag = (StateFlag) existing;
                    Bukkit.getLogger().log(Level.INFO,"[ShopRevanced] WorldGuard flag already registered, reusing StateFlag: '" + FLAG_ALLOW_SHOP + "'");
                }
                // Might be legacy flag, but we can still use it.
                else if (existing instanceof BooleanFlag) {
                    deprecated_boolean_allowShopFlag = (BooleanFlag) existing;
                    Bukkit.getLogger().log(Level.INFO,"[ShopRevanced] WorldGuard flag already registered, reusing BooleanFlag: '" + FLAG_ALLOW_SHOP + "' | Using deprecated 'BooleanFlag' (true/false), please update your regions to use a StateFlag (allow/deny)");
                }
                else {
                    // types don't match - this is bad news! some other plugin conflicts with you
                    // hopefully this never actually happens
                    Bukkit.getLogger().log(Level.SEVERE,"[ShopRevanced] Error while attempting to register WorldGuard flag '" + FLAG_ALLOW_SHOP + "', the flag will not be enforced! Another plugin might have already registered the flag with a different type. '" + FLAG_ALLOW_SHOP + "' must be a StateFlag, but is a '" + existing.getClass().getName() + "'! | " + e.getMessage());
                }
            } catch (Exception e) {
                Bukkit.getLogger().log(Level.SEVERE,"[ShopRevanced] Unknown Error while attempting to register WorldGuard flag '" + FLAG_ALLOW_SHOP + "' | " + e.getMessage());
            }

            // Verify registration was successful
            if (allowShopFlag == null && deprecated_boolean_allowShopFlag == null) {
                Bukkit.getLogger().log(Level.SEVERE,"[ShopRevanced] Unable to register WorldGuard flag '" + FLAG_ALLOW_SHOP + "', the flag will not be enforced!");
            } else {
                // Additional verification - check if the flag is actually in the registry
                Flag<?> verifyFlag = registry.get(FLAG_ALLOW_SHOP);
                if (verifyFlag == null) {
                    Bukkit.getLogger().log(Level.SEVERE,"[ShopRevanced] WorldGuard flag '" + FLAG_ALLOW_SHOP + "' registration verification failed - flag not found in registry!");
                    allowShopFlag = null;
                    deprecated_boolean_allowShopFlag = null;
                } else {
                    Bukkit.getLogger().log(Level.INFO,"[ShopRevanced] WorldGuard flag '" + FLAG_ALLOW_SHOP + "' registration verified successfully");
                }
            }
        }

        /**
         * Checks whether shop creation is allowed for the player at the location, using the
         * configured creation flag checks and, when required, the {@code allow-ShopRevanced} flag.
         *
         * @param worldGuardPlugin the enabled WorldGuard plugin instance
         * @param player the player trying to create a shop
         * @param loc the location of the prospective shop container
         * @param config the WorldGuard settings to evaluate
         * @return {@code true} if creation is allowed by the configured flag checks
         */
        public static boolean isShopAllowed(Plugin worldGuardPlugin, Player player, Location loc, WorldGuardConfig config) {
            assert worldGuardPlugin instanceof WorldGuardPlugin && worldGuardPlugin.isEnabled() && player != null && loc != null;
            WorldGuardPlugin wgPlugin = (WorldGuardPlugin) worldGuardPlugin;
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            LocalPlayer localPlayer = wgPlugin.wrapPlayer(player);

            // Check flag system first
            if (!checkFlags(query, localPlayer, loc, config.createShopFlags)) {
                return false;
            }

            // If flag checks pass, check if we need the allow-ShopRevanced flag
            if (config.requireAllowShopFlag) {
                /** Applies the allow-ShopRevanced flag restriction to this location. */
                return checkAllowShopFlag(query, localPlayer, loc);
            }
            
            return true;
        }

        /**
         * Checks whether the player may use an existing shop at the location according to the
         * configured use flag checks.
         *
         * @param worldGuardPlugin the enabled WorldGuard plugin instance
         * @param player the player trying to use the shop
         * @param loc the location of the shop container
         * @param config the WorldGuard settings to evaluate
         * @return {@code true} if shop use is allowed by the configured flag checks
         */
        public static boolean canUseShop(Plugin worldGuardPlugin, Player player, Location loc, WorldGuardConfig config) {
            assert worldGuardPlugin instanceof WorldGuardPlugin && worldGuardPlugin.isEnabled() && player != null && loc != null;
            WorldGuardPlugin wgPlugin = (WorldGuardPlugin) worldGuardPlugin;
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            LocalPlayer localPlayer = wgPlugin.wrapPlayer(player);

            /** Delegates to the configured use-shop flag checks for this location. */
            return checkFlags(query, localPlayer, loc, config.useShopFlags);
        }

        /**
         * Tests the {@code allow-ShopRevanced} flag at the location, preferring the registered
         * {@code StateFlag} and falling back to the deprecated {@code BooleanFlag}.
         *
         * @param query the WorldGuard region query to test against
         * @param player the wrapped player the flag is queried for
         * @param loc the Bukkit location to test
         * @return whether the flag allows shop activity; {@code false} when no usable flag was registered
         */
        private static boolean checkAllowShopFlag(RegionQuery query, LocalPlayer player, Location loc) {
            com.sk89q.worldedit.util.Location wgLoc = BukkitAdapter.adapt(loc);
            
            if (allowShopFlag != null) {
                return query.testState(wgLoc, player, allowShopFlag);
            } else if (deprecated_boolean_allowShopFlag != null) {
                Boolean shopFlagValue = query.queryValue(wgLoc, player, deprecated_boolean_allowShopFlag);
                return Boolean.TRUE.equals(shopFlagValue);
            }
            
            return false;
        }

        /**
         * Evaluates the tiered flag policy for the location: hard allow flags, then deny flags,
         * then allow flags, and finally the configured default action.
         *
         * @param query the WorldGuard region query to test against
         * @param player the wrapped player the flags are queried for
         * @param loc the Bukkit location to test
         * @param flagConfig the tiered flag-check policy to apply
         * @return whether the action governed by {@code flagConfig} is allowed at the location
         */
        private static boolean checkFlags(RegionQuery query, LocalPlayer player, Location loc, WorldGuardConfig.FlagCheckConfig flagConfig) {
            com.sk89q.worldedit.util.Location wgLoc = BukkitAdapter.adapt(loc);
            
            // Tier 1: Hard Allow Flags - Always allow if any are set to ALLOW
            if (checkFlagList(query, wgLoc, player, flagConfig.hardAllowFlags, StateFlag.State.ALLOW)) {
                return true;
            }
            
            // Tier 2: Deny Flags - Block if any are set to DENY
            if (checkFlagList(query, wgLoc, player, flagConfig.denyFlags, StateFlag.State.DENY)) {
                return false;
            }
            
            // Tier 3: Allow Flags - Allow if any are set to ALLOW
            if (checkFlagList(query, wgLoc, player, flagConfig.allowFlags, StateFlag.State.ALLOW)) {
                return true;
            }
            
            // Tier 4: Default Action
            return "ALLOW".equalsIgnoreCase(flagConfig.defaultAction);
        }

        /**
         * Checks whether any of the named flags resolves to a registered {@code StateFlag} and
         * currently queries to the target state at the location.
         *
         * @param query the WorldGuard region query to test against
         * @param wgLoc the adapted WorldEdit location to test
         * @param player the wrapped player the flags are queried for
         * @param flagNames the configured flag names to check, ignored when {@code null}
         * @param targetState the flag state that permits the action
         * @return {@code true} if at least one flag matches the target state
         */
        private static boolean checkFlagList(RegionQuery query, com.sk89q.worldedit.util.Location wgLoc, 
                                             LocalPlayer player, List<String> flagNames, StateFlag.State targetState) {
            for (String flagName : flagNames) {
                StateFlag flag = getStateFlagByName(flagName);
                if (flag != null) {
                    StateFlag.State state = query.queryState(wgLoc, player, flag);
                    if (state == targetState) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Resolves a configured flag name to a registered {@code StateFlag}, caching successful
         * lookups; names that are missing or not {@code StateFlag}s log a warning.
         *
         * @param flagName the flag name to resolve; names that are {@code null} or blank return
         *        {@code null} immediately
         * @return the registered {@code StateFlag}, or {@code null} when it does not exist or has
         *         a different type
         */
        private static StateFlag getStateFlagByName(String flagName) {
            if (flagName == null || flagName.trim().isEmpty()) {
                return null;
            }
            
            return flagCache.computeIfAbsent(flagName, name -> {
                try {
                    Flag<?> flag = registry.get(name);
                    if (flag instanceof StateFlag) {
                        return (StateFlag) flag;
                    }
                } catch (Exception e) {
                    // Flag not found, log warning
                    Bukkit.getLogger().warning("WorldGuard flag '" + name + "' not found or not a StateFlag");
                }
                return null;
            });
        }

        /** Holds static WorldGuard members only; not instantiable. */
        private Internal() {
        }
    }

    /**
     * Returns whether the player may create a shop at the location under WorldGuard protection.
     * Fails open (allows) when the integration is disabled, WorldGuard is absent, the player is an
     * operator, or the WorldGuard API cannot be consulted.
     *
     * @param player the player trying to create the shop
     * @param location the location of the prospective shop container
     * @return {@code true} unless an active WorldGuard restriction denies creation
     */
    public static boolean canCreateShop(Player player, Location location) {
        ShopRevanced plugin = ShopRevanced.getPlugin();
        if (plugin == null || !plugin.isWorldGuardIntegrationEnabled()) {
            return true;
        }
        // Check if the WorldGuard plugin even exists on the server
        if (!plugin.worldGuardExists()) {
            return true;
        }
        if (player.isOp() || (plugin.usePerms() && player.hasPermission("ShopRevanced.operator"))) {
            return true;
        }
        try {
            Plugin wgPlugin = getPlugin();
            if (wgPlugin == null || !wgPlugin.isEnabled()) return true;
            return Internal.isShopAllowed(wgPlugin, player, location, plugin.getWorldGuardConfig());
        } catch (Exception | NoClassDefFoundError ignore) {
        }
        return true;
    }

    /**
     * Returns whether the player may use a shop at the location under WorldGuard protection. Like
     * {@link #canCreateShop}, it fails open when the integration is disabled, WorldGuard is
     * absent, the player is an operator, or the WorldGuard classes cannot be loaded.
     *
     * @param player the player trying to use the shop
     * @param location the location of the shop container
     * @return {@code true} unless an active WorldGuard restriction denies shop use
     */
    public static boolean canUseShop(Player player, Location location) {
        ShopRevanced plugin = ShopRevanced.getPlugin();
        if (plugin == null || !plugin.isWorldGuardIntegrationEnabled()) {
            return true;
        }
        if (!plugin.worldGuardExists()) {
            return true;
        }
        if (player.isOp() || (plugin.usePerms() && player.hasPermission("ShopRevanced.operator"))) {
            return true;
        }
        try {
            Plugin wgPlugin = getPlugin();
            if (wgPlugin == null || !wgPlugin.isEnabled()) return true;
            
            return Internal.canUseShop(wgPlugin, player, location, plugin.getWorldGuardConfig());
        } catch (NoClassDefFoundError ignore) {
        }
        return true;
    }

    /**
     * Returns whether the player owns every WorldGuard region covering the location. Unlike the
     * shop checks this fails closed, returning {@code false} when the integration is disabled,
     * WorldGuard is absent, no region applies, or the WorldGuard classes cannot be loaded.
     *
     * @param player the player whose region ownership is checked
     * @param location the location to inspect
     * @return {@code true} only if the player is owner of all applicable regions at the location
     */
    public static boolean isRegionOwner(Player player, Location location) {
        ShopRevanced plugin = ShopRevanced.getPlugin();
        if (plugin == null || !plugin.isWorldGuardIntegrationEnabled()) {
            return false;
        }
        if (!plugin.worldGuardExists()) {
            return false;
        }
        try {
            LocalPlayer localPlayer = WorldGuardPlugin.inst().wrapPlayer(player);
            RegionManager regions = WorldGuard.getInstance().getPlatform().getRegionContainer().get(localPlayer.getWorld());
            BlockVector3 vLoc = BlockVector3.at(location.getX(), location.getY(), location.getZ());
            if(regions == null || regions.size() == 0)
                return false;

            ApplicableRegionSet set = regions.getApplicableRegions(vLoc);
            if (set.size() == 0)
                return false;

            if(regions.getApplicableRegions(vLoc).isOwnerOfAll(localPlayer)){
                return true;
            }
        } catch (NoClassDefFoundError ignore) {
        }
        return false;
    }
}


