package com.theflood424k.shoprevanced.compat;

import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Logger;

/**
 * Loads optional platform compatibility providers without coupling the base
 * Paper plugin to a server-specific implementation.
 */
public final class CompatibilityManager {

    private static final Logger LOGGER = Logger.getLogger(CompatibilityManager.class.getName());

    private CompatibilityManager() {
    }

    /**
     * Finds providers that apply to the current server.
     *
     * @param server server implementation
     * @return detected providers
     */
    public static List<CompatibilityProvider> detect(Server server) {
        return detect(server, CompatibilityManager.class.getClassLoader());
    }

    /**
     * Finds providers that apply to the current server, tolerating broken service
     * declarations: a malformed {@code META-INF/services} entry or a provider that
     * fails while detecting is skipped with a warning instead of aborting plugin
     * enable, because these integrations are optional.
     *
     * @param server      server implementation
     * @param classLoader loader used to discover provider declarations
     * @return detected providers
     */
    public static List<CompatibilityProvider> detect(Server server, ClassLoader classLoader) {
        List<CompatibilityProvider> detected = new ArrayList<>();
        ServiceLoader<CompatibilityProvider> providers =
                ServiceLoader.load(CompatibilityProvider.class, classLoader);
        for (Iterator<CompatibilityProvider> iterator = providers.iterator(); iterator.hasNext(); ) {
            CompatibilityProvider provider;
            try {
                provider = iterator.next();
            } catch (ServiceConfigurationError error) {
                LOGGER.warning("Skipping invalid Shop compatibility provider: " + error.getMessage());
                continue;
            }
            try {
                if (provider.isAvailable(server)) {
                    detected.add(provider);
                }
            } catch (RuntimeException error) {
                LOGGER.warning("Skipping Shop compatibility provider '" + provider.id()
                        + "' that failed during detection: " + error.getMessage());
            }
        }
        return List.copyOf(detected);
    }
}
