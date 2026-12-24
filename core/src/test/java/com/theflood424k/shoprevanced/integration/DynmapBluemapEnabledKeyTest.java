package com.theflood424k.shoprevanced.integration;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.Optional;
import java.util.function.Consumer;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.dynmap.DynmapAPI;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import com.tcoded.folialib.FoliaLib;
import com.tcoded.folialib.impl.PlatformScheduler;
import com.tcoded.folialib.wrapper.task.WrappedTask;
import de.bluecolored.bluemap.api.BlueMapAPI;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.handler.ShopRevancedHandler;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;

/**
 * Verifies the Dynmap/BlueMap enable-key alignment fix (D2).
 *
 * <p>{@link ShopRevanced#onEnable()} reads {@code dynmap-marker.enabled} /
 * {@code bluemap-marker.enabled} from config and passes the result to {@link
 * IntegrationManager#setDynmapEnabled(boolean)} / {@link
 * IntegrationManager#setBluemapEnabled(boolean)}. {@link
 * IntegrationManager#initDynmap()} / {@link IntegrationManager#initBlueMap()}
 * only create + register the hook listener when the matching plugin is present
 * <em>and</em> the flag is true.
 *
 * <p>Each test mirrors that wiring by constructing an {@link IntegrationManager},
 * setting the flag from the config key, registering a mock plugin, and invoking
 * the (private) gating method reflectively — without running the full
 * {@code initialize()} (which would pull in Vault/economy and every other
 * optional integration).
 */
public class DynmapBluemapEnabledKeyTest extends BaseMockBukkitTest {

    @Test
    void dynmapMarkerEnabled_withDynmapPresent_createsHookListener() {
        // The shipped config key dynmap-marker.enabled is true
        getPlugin().getConfig().set("dynmap-marker.enabled", true);
        assertTrue(getPlugin().getConfig().getBoolean("dynmap-marker.enabled", false),
                "config must read the dynmap-marker.enabled key");

        // Dynmap is present on the server
        mockPlugin("dynmap", DynmapAPI.class);

        IntegrationManager im = new IntegrationManager(getPlugin());
        im.setDynmapEnabled(getPlugin().getConfig().getBoolean("dynmap-marker.enabled", false));
        invokePrivate(im, "initDynmap");

        assertNotNull(im.getDynmapHookListener(),
                "Dynmap hook listener should be created when dynmap-marker.enabled is true and Dynmap is present");
    }

    @Test
    void dynmapMarkerDisabled_orDynmapAbsent_noHookListener() {
        // dynmap-marker.enabled absent/false (default) -> disabled regardless of plugin presence
        IntegrationManager im = new IntegrationManager(getPlugin());
        im.setDynmapEnabled(getPlugin().getConfig().getBoolean("dynmap-marker.enabled", false));
        invokePrivate(im, "initDynmap");
        assertNull(im.getDynmapHookListener(),
                "no Dynmap hook listener when dynmap-marker.enabled is false/absent and no Dynmap plugin");
    }

    @Test
    void dynmapPresentButDisabled_noHookListener() {
        // Dynmap plugin present but dynmap-marker.enabled explicitly false -> still disabled
        setRawConfig("dynmap-marker.enabled", "false");
        mockPlugin("dynmap", DynmapAPI.class);

        IntegrationManager im = new IntegrationManager(getPlugin());
        im.setDynmapEnabled(getPlugin().getConfig().getBoolean("dynmap-marker.enabled", false));
        invokePrivate(im, "initDynmap");

        assertNull(im.getDynmapHookListener(),
                "no Dynmap hook listener when Dynmap is present but dynmap-marker.enabled is false");
    }

    @Test
    void bluemapMarkerEnabled_withBlueMapPresent_createsHookListener() {
        // The shipped config key bluemap-marker.enabled is true
        getPlugin().getConfig().set("bluemap-marker.enabled", true);
        assertTrue(getPlugin().getConfig().getBoolean("bluemap-marker.enabled", false),
                "config must read the bluemap-marker.enabled key");

        mockPlugin("BlueMap");

        // Spy the plugin so FoliaLib's scheduler can be stubbed. Production
        // IntegrationManager.initBlueMap() creates the listener 20 ticks later via
        // FoliaLib.getScheduler().runTimer(consumer, 20L, 20L); run the scheduled
        // consumer synchronously so listener creation can be asserted directly.
        ShopRevanced pluginSpy = Mockito.spy(getPlugin());
        Mockito.when(pluginSpy.getDataFolder())
                .thenReturn(new File(System.getProperty("java.io.tmpdir")));
        FoliaLib foliaLib = Mockito.mock(FoliaLib.class);
        PlatformScheduler scheduler = Mockito.mock(PlatformScheduler.class);
        Mockito.when(pluginSpy.getFoliaLib()).thenReturn(foliaLib);
        Mockito.when(foliaLib.getScheduler()).thenReturn(scheduler);
        Mockito.doAnswer(invocation -> {
            Consumer<WrappedTask> consumer = invocation.getArgument(0, Consumer.class);
            consumer.accept(Mockito.mock(WrappedTask.class));
            return null;
        }).when(scheduler).runTimer(Mockito.<Consumer<WrappedTask>>any(), Mockito.anyLong(), Mockito.anyLong());

        ShopRevancedHandler handler = Mockito.mock(ShopRevancedHandler.class);
        Mockito.when(pluginSpy.getShopRevancedHandler()).thenReturn(handler);

        IntegrationManager im = new IntegrationManager(pluginSpy);
        im.setBluemapEnabled(getPlugin().getConfig().getBoolean("bluemap-marker.enabled", false));
        try (MockedStatic<BlueMapAPI> bluemapApi = Mockito.mockStatic(BlueMapAPI.class)) {
            bluemapApi.when(BlueMapAPI::getInstance)
                    .thenReturn(Optional.of(Mockito.mock(BlueMapAPI.class)));
            invokePrivate(im, "initBlueMap");
        }

        assertNotNull(im.getBluemapHookListener(),
                "BlueMap hook listener should be created when bluemap-marker.enabled is true and BlueMap is present");
    }

    @Test
    void bluemapMarkerDisabled_orBlueMapAbsent_noHookListener() {
        IntegrationManager im = new IntegrationManager(getPlugin());
        im.setBluemapEnabled(getPlugin().getConfig().getBoolean("bluemap-marker.enabled", false));
        invokePrivate(im, "initBlueMap");
        assertNull(im.getBluemapHookListener(),
                "no BlueMap hook listener when bluemap-marker.enabled is false/absent and no BlueMap plugin");
    }

    @Test
    void bluemapPresentButDisabled_noHookListener() {
        setRawConfig("bluemap-marker.enabled", "false");
        mockPlugin("BlueMap");

        IntegrationManager im = new IntegrationManager(getPlugin());
        im.setBluemapEnabled(getPlugin().getConfig().getBoolean("bluemap-marker.enabled", false));
        invokePrivate(im, "initBlueMap");

        assertNull(im.getBluemapHookListener(),
                "no BlueMap hook listener when BlueMap is present but bluemap-marker.enabled is false");
    }

    /** Creates a mock {@link JavaPlugin} whose {@link #getName()} and {@link
     * PluginDescriptionFile#getName()} return {@code name}, registered under
     * {@code name} so {@code PluginManager#getPlugin(name)} returns it. {@code
     * extraInterfaces} may add marker-API interfaces. Mocking {@link JavaPlugin}
     * (rather than plain {@link Plugin}) also lets MockBukkit tear-down call
     * {@code disablePlugin} without throwing "Not a JavaPlugin". */
    private Plugin mockPlugin(String name, Class<?>... extraInterfaces) {
        var settings = Mockito.withSettings().defaultAnswer(Mockito.RETURNS_DEFAULTS);
        if (extraInterfaces.length > 0) {
            settings = settings.extraInterfaces(extraInterfaces);
        }
        Plugin plugin = Mockito.mock(JavaPlugin.class, settings);
        var description = Mockito.mock(PluginDescriptionFile.class);
        Mockito.when(plugin.getName()).thenReturn(name);
        Mockito.when(plugin.getDescription()).thenReturn(description);
        Mockito.when(description.getName()).thenReturn(name);
        getServer().getPluginManager().registerLoadedPlugin(plugin);
        return plugin;
    }

    private static void invokePrivate(Object target, String methodName) {
        try {
            var method = target.getClass().getDeclaredMethod(methodName);
            method.setAccessible(true);
            method.invoke(target);
        } catch (Exception e) {
            throw new RuntimeException("Failed to invoke private method " + methodName, e);
        }
    }
}
