package com.theflood424k.shoprevanced.debug;

import com.theflood424k.shoprevanced.ShopRevanced;

import java.util.function.Consumer;

/**
 * Resolves the active {@link DebugSettings} at runtime.
 *
 * <p>Production builds ship only {@link ProductionDebugSettings}. The ShopRevanced-Debug
 * distribution additionally contains {@code ShopDebugSettings}, which is detected
 * reflectively (the same soft-detection convention used for optional integrations) so
 * debug tooling is never compiled into the production jar.</p>
 */
public final class DebugBridge {

    private static final String DEBUG_SETTINGS_CLASS = "com.theflood424k.shoprevanced.debug.ShopDebugSettings";
    private static final Object INITIALIZATION_LOCK = new Object();

    private static volatile DebugSettings settings = ProductionDebugSettings.INSTANCE;
    private static boolean debugModuleDetected;

    private DebugBridge() {}

    /**
     * Loads the debug module's settings when present, otherwise falls back to production
     * defaults. Called from the plugin wherever config.yml is (re)read.
     *
     * @param plugin the running plugin instance
     */
    public static void initialize(ShopRevanced plugin) {
        synchronized (INITIALIZATION_LOCK) {
            DebugSettings detectedSettings;
            try {
                detectedSettings = (DebugSettings) Class.forName(DEBUG_SETTINGS_CLASS)
                        .getConstructor(ShopRevanced.class)
                        .newInstance(plugin);
            } catch (ClassNotFoundException absent) {
                // Production build: no debug tooling is compiled in.
                detectedSettings = ProductionDebugSettings.INSTANCE;
            } catch (ReflectiveOperationException e) {
                detectedSettings = ProductionDebugSettings.INSTANCE;
                plugin.getLogger().warning("Failed to load the Shop debug module: " + e);
            }

            updateActiveSettingsLocked(detectedSettings, plugin.getLogger()::info);
        }
    }

    /**
     * Updates the active settings and reports a detection-state change. Package-private
     * so the transition behavior can be tested without constructing a server plugin.
     *
     * @param newSettings settings to activate
     * @param detectionLogger receives messages only when the active implementation changes
     */
    static void updateActiveSettings(DebugSettings newSettings, Consumer<String> detectionLogger) {
        synchronized (INITIALIZATION_LOCK) {
            updateActiveSettingsLocked(newSettings, detectionLogger);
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

    private static void updateActiveSettingsLocked(DebugSettings newSettings, Consumer<String> detectionLogger) {
        boolean debugModuleWasActive = debugModuleDetected;
        boolean debugModuleIsActive = usesDebugModule(newSettings);

        settings = newSettings;
        debugModuleDetected = debugModuleIsActive;

        if (debugModuleIsActive && !debugModuleWasActive) {
            detectionLogger.accept("Shop debug module detected: config.yml `debug` developer tools are active");
        } else if (debugModuleWasActive && !debugModuleIsActive) {
            detectionLogger.accept("Shop debug module is no longer detected: production debug defaults are active");
        }
    }

    private static boolean usesDebugModule(DebugSettings candidate) {
        return candidate != null && DEBUG_SETTINGS_CLASS.equals(candidate.getClass().getName());
    }
}
