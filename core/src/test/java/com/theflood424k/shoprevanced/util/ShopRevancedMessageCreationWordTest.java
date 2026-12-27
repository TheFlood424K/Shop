package com.theflood424k.shoprevanced.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Files;
import java.util.Map;
import java.util.Objects;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * Verifies sign creation-word config/code agreement against the shipped
 * {@code signConfig.yml} and the resolution precedence in
 * {@link ShopRevancedMessage#loadCreationWords(YamlConfiguration)} /
 * {@link ShopRevancedMessage#resolveShopCreationWord(YamlConfiguration)}.
 */
class ShopRevancedMessageCreationWordTest {

    private static YamlConfiguration loadShippedSignConfig() throws Exception {
        var url = ShopRevancedMessageCreationWordTest.class.getClassLoader().getResource("signConfig.yml");
        assertNotNull(url, "signConfig.yml must be on the test classpath");
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(Files.readString(java.nio.file.Paths.get(url.toURI())));
        return config;
    }

    @Test
    void shopCreationWordResolvesFromShippedShopKey() throws Exception {
        YamlConfiguration config = loadShippedSignConfig();

        String shippedShopWord = config.getString("sign_creation.SHOP");
        assertEquals("shop", shippedShopWord,
                "shipped signConfig.yml must define sign_creation.SHOP as \"shop\"");

        Map<String, String> words = ShopRevancedMessage.loadCreationWords(config);
        assertEquals(shippedShopWord, words.get("ShopRevanced"),
                "the ShopRevanced creation word must resolve from the shipped sign_creation.SHOP key "
                        + "so a stock sign with line 1 \"shop\" creates a shop");
    }

    @Test
    void allTypeWordsResolveToShippedValues() throws Exception {
        YamlConfiguration config = loadShippedSignConfig();
        Map<String, String> words = ShopRevancedMessage.loadCreationWords(config);

        assertEquals(config.getString("sign_creation.SELL").toLowerCase(), words.get("SELL"));
        assertEquals(config.getString("sign_creation.BUY").toLowerCase(), words.get("BUY"));
        assertEquals(config.getString("sign_creation.BARTER").toLowerCase(), words.get("BARTER"));
        assertEquals(config.getString("sign_creation.GAMBLE").toLowerCase(), words.get("GAMBLE"));
        assertEquals(config.getString("sign_creation.ADMIN").toLowerCase(), words.get("ADMIN"));
        assertEquals(config.getString("sign_creation.COMBO").toLowerCase(), words.get("COMBO"));
    }

    @Test
    void shopCreationWordHonorsExplicitShopRevancedKey() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("sign_creation.ShopRevanced", "REVANCED");
        config.set("sign_creation.SHOP", "shop");

        // an explicitly configured sign_creation.ShopRevanced wins over sign_creation.SHOP
        assertEquals("revanced", ShopRevancedMessage.resolveShopCreationWord(config));
    }

    @Test
    void shopCreationWordFallsBackToShopKey() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("sign_creation.SHOP", "shop");

        assertEquals("shop", ShopRevancedMessage.resolveShopCreationWord(config));
    }

    @Test
    void shopCreationWordLastResortFallback() {
        YamlConfiguration config = new YamlConfiguration();

        assertEquals("[ShopRevanced]", ShopRevancedMessage.resolveShopCreationWord(config));
    }
}
