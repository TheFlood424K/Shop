package com.theflood424k.shoprevanced.compat;

import org.bukkit.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Tests that {@link CompatibilityManager} tolerates broken service declarations:
 * a malformed {@code META-INF/services} entry or a provider that fails during
 * detection must be skipped instead of aborting plugin enable.
 */
class CompatibilityManagerTest {

    private static final String SERVICE_FILE =
            "META-INF/services/com.theflood424k.shoprevanced.compat.CompatibilityProvider";

    @TempDir
    Path tempDir;

    @Test
    void detectShouldSkipMalformedProvidersAndKeepValidOnes() throws IOException {
        writeServiceFile(WorkingProvider.class.getName(), "com.example.missing.MissingProvider");

        List<CompatibilityProvider> detected = CompatibilityManager.detect(mock(Server.class), newLoader());

        assertEquals(1, detected.size(), "Only the valid provider should be detected");
        assertInstanceOf(WorkingProvider.class, detected.get(0));
    }

    @Test
    void detectShouldReturnEmptyWhenAllEntriesAreMalformed() throws IOException {
        writeServiceFile("com.example.missing.MissingProvider");

        List<CompatibilityProvider> detected = CompatibilityManager.detect(mock(Server.class), newLoader());

        assertTrue(detected.isEmpty(), "No valid provider should be detected");
    }

    @Test
    void detectShouldSkipProviderThatFailsDuringDetection() throws IOException {
        writeServiceFile(WorkingProvider.class.getName(), ThrowingProvider.class.getName());

        List<CompatibilityProvider> detected = CompatibilityManager.detect(mock(Server.class), newLoader());

        assertEquals(1, detected.size(), "The failing provider should be skipped");
        assertInstanceOf(WorkingProvider.class, detected.get(0));
    }

    private URLClassLoader newLoader() throws MalformedURLException {
        return new URLClassLoader(new URL[]{tempDir.toUri().toURL()},
                CompatibilityManagerTest.class.getClassLoader());
    }

    private void writeServiceFile(String... entries) throws IOException {
        Path serviceFile = tempDir.resolve(SERVICE_FILE);
        Files.createDirectories(serviceFile.getParent());
        Files.write(serviceFile, String.join(System.lineSeparator(), entries).getBytes(StandardCharsets.UTF_8));
    }

    public static final class WorkingProvider implements CompatibilityProvider {
        @Override
        public String id() {
            return "test-working";
        }

        @Override
        public boolean isAvailable(Server server) {
            return true;
        }

        @Override
        public String describe(Server server) {
            return "test provider";
        }
    }

    public static final class ThrowingProvider implements CompatibilityProvider {
        @Override
        public String id() {
            return "test-throwing";
        }

        @Override
        public boolean isAvailable(Server server) {
            throw new IllegalStateException("detection failure");
        }

        @Override
        public String describe(Server server) {
            return "throwing provider";
        }
    }
}