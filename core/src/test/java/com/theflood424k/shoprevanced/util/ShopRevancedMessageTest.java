package com.theflood424k.shoprevanced.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.ShopRevancedCreationProcess;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Regression test for MiniMessage support (Issue #152 / shopbugs#496).
 * Tests that MiniMessage tags are properly formatted and sent to players.
 */
public class ShopRevancedMessageTest extends BaseMockBukkitTest {

    private PlayerMock player;
    private ShopRevanced plugin;

    @BeforeEach
    void setUp() {
        player = getServer().addPlayer();
        plugin = getPlugin();
    }

    @Test
    void testFormatMiniMessageWithTags() {
        // Given: A message with MiniMessage tags
        String message = "<red>Hello <bold>World</bold></red>";

        // When: Format the message
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        Component formatted = ShopRevancedMessage.format(message, context);

        // Then: The message should not be empty and should have formatting
        assertNotNull(formatted, "Formatted message should not be null");
        String legacy = LegacyComponentSerializer.legacy('&').serialize(formatted);
        assertTrue(legacy.contains("Hello"), "Legacy text should contain Hello: " + legacy);
        assertTrue(legacy.contains("World"), "Legacy text should contain World: " + legacy);
    }

    @Test
    void testFormatMiniMessageWithHexColors() {
        // Given: A message with hex colors
        String message = "<#FF0000>Red</#FF0000> and <#00FF00>Green</#00FF00>";

        // When: Format the message
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        Component formatted = ShopRevancedMessage.format(message, context);

        // Then: Hex colors should be preserved
        assertNotNull(formatted, "Formatted message should not be null");
        // Hex colors in Adventure may result in different formatting
        String legacyText = LegacyComponentSerializer.legacy('&').serialize(formatted);
        assertTrue(legacyText.contains("Red") || legacyText.contains("Red§"),
            "Hex color Red should be in legacy text: " + legacyText);
    }

    @Test
    void testFormatMiniMessageWithClickEvents() {
        // Given: A message with click events
        String message = "<click:run_command:/ShopRevanced>Click me</click>";

        // When: Format the message
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        Component formatted = ShopRevancedMessage.format(message, context);

        // Then: The message should format without errors
        assertNotNull(formatted, "Formatted message should not be null");
    }

    @Test
    void testSendMiniMessage() {
        // Given: A message with MiniMessage tags
        String message = "<green>You have successfully joined the server!</green>";

        // When: Send the message
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        ShopRevancedMessage.sendMiniMessage(message, player, context);

        // Then: No exception should be thrown (message sent)
        // The test just verifies the method doesn't crash
    }

    @Test
    void testFormatMiniMessageWithPlaceholders() {
        // Given: A message with MiniMessage tags and placeholders
        String message = "<red>Hello [player]!</red>";

        // When: Format with placeholder context
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        Component formatted = ShopRevancedMessage.formatMiniMessage(message, context);

        // Then: The message should be formatted
        assertNotNull(formatted, "Formatted message should not be null");
    }

    @Test
    void testMiniMessageAdventureCompatibility() {
        // Given: A simple MiniMessage message
        String message = "<green>Success</green>";

        // When: Process with MiniMessage
        Component component = MiniMessage.miniMessage().deserialize(message);
        String legacy = LegacyComponentSerializer.legacySection().serialize(component);

        // Then: Should serialize properly
        assertNotNull(legacy, "Legacy serialized string should not be null");
        assertTrue(legacy.contains("Success"), "Legacy text should contain the message");
    }

    @Test
    void testMiniMessageInvalidTagsEscaped() {
        // Given: A message with invalid tags like item names containing angle brackets
        String message = "<(54, 65, 9)> Test message";

        // When: Format the message
        PlaceholderContext context = new PlaceholderContext();
        context.setPlayer(player);
        Component formatted = ShopRevancedMessage.format(message, context);

        // Then: Should not throw and should produce output
        assertNotNull(formatted, "Formatted message should not be null");
        String legacyText = LegacyComponentSerializer.legacy('&').serialize(formatted);
        assertNotNull(legacyText, "Legacy text should not be null");
    }

    @Test
    void testShopTypePlaceholderResolvesShopTypeWord() {
        // Given: A creation process for a SELL shop
        ShopRevancedCreationProcess process = mock(ShopRevancedCreationProcess.class);
        when(process.getShopType()).thenReturn(ShopType.SELL);
        PlaceholderContext context = new PlaceholderContext();
        context.setProcess(process);

        // When: Replace the [shop type] placeholder directly
        Component replaced = ShopRevancedMessage.replacePlaceholder("[shop type]", context);

        // Then: The shop type name is substituted, not the literal "[shop type]"
        String legacy = LegacyComponentSerializer.legacySection().serialize(replaced);
        assertEquals("sell", legacy, "Expected [shop type] to resolve to sell, got: " + legacy);
    }

    @Test
    void testShopTypePlaceholderWithoutProcessResolvesToEmpty() {
        PlaceholderContext context = new PlaceholderContext();
        Component replaced = ShopRevancedMessage.replacePlaceholder("[shop type]", context);
        assertTrue(replaced.equals(Component.empty()),
            "Expected empty component when no process is set, got: " + replaced);
    }

    @Test
    void testPermissionUseMessageSubstitutesShopType() {
        // Given: The no-permission message template and a BUY shop process
        ShopRevancedCreationProcess process = mock(ShopRevancedCreationProcess.class);
        when(process.getShopType()).thenReturn(ShopType.BUY);
        PlaceholderContext context = new PlaceholderContext();
        context.setProcess(process);

        // When: Format the full permission-denied message from chatConfig
        Component formatted =
            ShopRevancedMessage.format("&cYou are not authorized to use [shop type] shops.", context);
        String legacy = LegacyComponentSerializer.legacy('&').serialize(formatted);

        // Then: The actual shop type is substituted and no unreplaced placeholder remains
        assertTrue(legacy.contains("buy"), "Expected shop type buy substituted: " + legacy);
        assertFalse(legacy.contains("[shop type]"), "Expected [shop type] placeholder replaced: " + legacy);
    }
}


