package com.theflood424k.shoprevanced.integration.features;

import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
public class CommandSearchDispatchTest extends BaseMockBukkitTest {

    private PlayerMock searchPlayer() {
        PlayerMock player = getServer().addPlayer("Searcher");
        player.setOp(true);
        player.addAttachment(getPlugin(), "ShopRevanced.search", true);
        return player;
    }

    @Test
    void searchWithItemShouldReachSearchHandler() {
        PlayerMock player = searchPlayer();

        var command = getServer().getCommandMap().getCommand("shop");
        assertNotNull(command, "shop command should be registered");
        boolean result = command.execute(player, "shop", new String[]{"search", "diamond"});
        assertTrue(result);

        String message = waitForNextMessage(player);
        assertNotNull(message,
                "/shop search <item> must produce output; a silent no-op means the dispatch was dropped");
        assertTrue(message.contains("no shops"),
                "Search should run and report results: " + message);
    }

    @Test
    void bareSearchShouldShowUsage() {
        PlayerMock player = searchPlayer();

        var command = getServer().getCommandMap().getCommand("shop");
        assertNotNull(command);
        boolean result = command.execute(player, "shop", new String[]{"search"});
        assertTrue(result);

        String message = waitForNextMessage(player);
        assertNotNull(message);
        assertTrue(message.contains("Usage"), "Bare /shop search should show usage: " + message);
    }
}
