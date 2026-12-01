package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.ShopRevanced;

/**
 * Resolves the active {@link DebugSettings} at runtime.
 *
 * <p>Production builds ship only {@link ProductionDebugSettings}. The Shop-Debug
 * distribution additionally contains {@code ShopDebugSettings}, which is detected
 * reflectively (the same soft-detection convention used for optional integrations) so
 * debug tooling is never compiled into the production jar.</p>
 */
public final class DebugBridge {

    private static final String DEBUG_SETTINGS_CLASS = "com.theflood424k.shoprevanced.debug.ShopDebugSettings";

    private static volatile DebugSettings settings = ProductionDebugSettings.INSTANCE;

    private DebugBridge() {}

    /**
     * Loads the debug module's settings when present, otherwise falls back to production
     * defaults. Called from the plugin wherever config.yml is (re)read.
     *
     * @param plugin the running plugin instance
     */
    public static void initialize(ShopRevanced plugin) {
        try {
            settings = (DebugSettings) Class.forName(DEBUG_SETTINGS_CLASS)
                    .getConstructor(ShopRevanced.class)
                    .newInstance(plugin);
            plugin.getLogger().info("Shop debug module detected: config.yml `debug` developer tools are active");
        } catch (ClassNotFoundException absent) {
            // Production build: no debug tooling is compiled in.
            settings = ProductionDebugSettings.INSTANCE;
        } catch (ReflectiveOperationException e) {
            settings = ProductionDebugSettings.INSTANCE;
            plugin.getLogger().warning("Failed to load the Shop debug module: " + e);
        }
    }

    /** Returns the active debug settings (production defaults unless the debug module is present). */
    public static DebugSettings get() {
        return settings;
    }

    /**
     * Replaces the active settings. Intended for tests; production code should treat the
     * active settings as read-only.
     *
     * @param newSettings settings to install
     */
    public static void setSettings(DebugSettings newSettings) {
        settings = newSettings;
    }
}
