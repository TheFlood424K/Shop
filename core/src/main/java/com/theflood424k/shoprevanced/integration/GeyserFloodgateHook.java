package com.theflood424k.shoprevanced.integration;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import com.theflood424k.shoprevanced.ShopRevanced;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.geyser.api.GeyserApi;

public class GeyserFloodgateHook implements Listener {

    /**
     * Whether the Geyser API class is loadable from this plugin's classloader.
     * Absent on backends where Geyser-Spigot/Floodgate is not installed (e.g. Geyser runs on a Velocity proxy).
     */
    private static final boolean GEYSER_API_AVAILABLE = isApiAvailable("org.geysermc.geyser.api.GeyserApi");

    /**
     * Whether the Floodgate API class is loadable from this plugin's classloader.
     */
    private static final boolean FLOODGATE_API_AVAILABLE = isApiAvailable("org.geysermc.floodgate.api.FloodgateApi");

    private ShopRevanced plugin;

    public GeyserFloodgateHook(ShopRevanced instance) {
        plugin = instance;
    }

    /**
     * True when either the Geyser or Floodgate API class is present and loadable.
     * Used by IntegrationManager to decide whether to register this listener at all.
     */
    public static boolean isApiAvailable() {
        return GEYSER_API_AVAILABLE || FLOODGATE_API_AVAILABLE;
    }

    /**
     * Checks whether a player is a Bedrock player connecting via GeyserMC.
     * Returns false if Geyser API is not available or the player is not a Bedrock player.
     * Never throws when the Geyser API classes are absent.
     */
    public boolean isBedrockPlayer(Player player) {
        if (player == null || !GEYSER_API_AVAILABLE) {
            return false;
        }
        try {
            var api = GeyserApi.api();
            return api != null && api.isBedrockPlayer(player.getUniqueId());
        } catch (LinkageError e) {
            return false;
        }
    }

    /**
     * Checks whether a player is a Floodgate-verified Bedrock player.
     * Floodgate allows Bedrock players to join Java servers without a Java edition account.
     * Never throws when the Floodgate API classes are absent.
     */
    public boolean isFloodgatePlayer(Player player) {
        if (player == null || !FLOODGATE_API_AVAILABLE) {
            return false;
        }
        try {
            var api = FloodgateApi.getInstance();
            return api != null && api.isFloodgatePlayer(player.getUniqueId());
        } catch (LinkageError e) {
            return false;
        }
    }

    private static boolean isApiAvailable(String className) {
        try {
            Class.forName(className, false, GeyserFloodgateHook.class.getClassLoader());
            return true;
        } catch (LinkageError | ClassNotFoundException e) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (isBedrockPlayer(player)) {
            if (isFloodgatePlayer(player)) {
                plugin.getLogger().notice("Bedrock player " + player.getName() + " joined via Floodgate");
            } else {
                plugin.getLogger().notice("Bedrock player " + player.getName() + " joined via GeyserMC");
            }
        }
    }
}



