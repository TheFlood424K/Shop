package com.theflood424k.shoprevanced.debug;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the ShopRevanced-Debug detection lifecycle in {@link DebugBridge}.
 */
@Isolated
class DebugBridgeInitializationTest {

    private static final String DETECTION_MESSAGE =
            "Shop debug module detected: config.yml `debug` developer tools are active";
    private static final String DISAPPEARANCE_MESSAGE =
            "Shop debug module is no longer detected: production debug defaults are active";

    @AfterEach
    void restoreProductionDefaults() {
        DebugBridge.updateActiveSettings(ProductionDebugSettings.INSTANCE, message -> { });
    }

    @Test
    void repeatedActivationReloadsSettingsWithoutDuplicateDetectionLogs() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        List<String> detectionMessages = new ArrayList<>();

        DebugBridge.updateActiveSettings(ShopDebugSettings.fromConfig(config), detectionMessages::add);

        assertFalse(DebugBridge.get().forceResaveAll());
        assertEquals(List.of(DETECTION_MESSAGE), detectionMessages);

        int contenders = 4;
        ExecutorService executor = Executors.newFixedThreadPool(contenders);
        try {
            CyclicBarrier startBarrier = new CyclicBarrier(contenders);
            List<Future<?>> initializations = new ArrayList<>();
            for (int i = 0; i < contenders; i++) {
                initializations.add(executor.submit(() -> {
                    startBarrier.await();
                    DebugBridge.updateActiveSettings(ShopDebugSettings.fromConfig(config), detectionMessages::add);
                    return null;
                }));
            }
            for (Future<?> initialization : initializations) {
                initialization.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, detectionMessages.size());

        config.set("debug.forceResaveAll", true);
        DebugBridge.updateActiveSettings(ShopDebugSettings.fromConfig(config), detectionMessages::add);

        assertTrue(DebugBridge.get().forceResaveAll());
        assertEquals(1, detectionMessages.size());

        DebugBridge.updateActiveSettings(ProductionDebugSettings.INSTANCE, detectionMessages::add);

        assertEquals(List.of(DETECTION_MESSAGE, DISAPPEARANCE_MESSAGE), detectionMessages);
    }
}
