package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.handler.LogHandler;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("integration")
class LogHandlerStartupFailureTest extends BaseMockBukkitTest {

    @Test
    void migrationFailureLeavesOriginalAndDoesNotOpenConnectionPool() throws Exception {
        Path database = getPlugin().getDataFolder().toPath().resolve("data/startup_failure_history");
        Path databaseFile = database.resolveSibling(database.getFileName() + ".mv.db");
        Files.createDirectories(databaseFile.getParent());
        byte[] original = "not an H2 database".getBytes(StandardCharsets.UTF_8);
        Files.write(databaseFile, original);

        YamlConfiguration config = new YamlConfiguration();
        config.set("logging.type", "FILE");
        config.set("logging.databaseName", "startup_failure_history");
        config.set("logging.user", "sa");
        config.set("logging.password", "");

        LogHandler handler = new LogHandler(getPlugin(), config);

        assertFalse(handler.isEnabled());
        Field dataSourceField = LogHandler.class.getDeclaredField("dataSource");
        dataSourceField.setAccessible(true);
        assertNull(dataSourceField.get(handler), "a failed migration must not construct HikariCP");
        assertArrayEquals(original, Files.readAllBytes(databaseFile));
    }
}
