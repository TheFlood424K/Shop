package com.theflood424k.shoprevanced.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

import lol.simeon.testify.client.bot.MinecraftBot;
import lol.simeon.testify.core.model.BlockFace;
import lol.simeon.testify.core.model.BlockPosition;
import lol.simeon.testify.core.model.Hand;
import lol.simeon.testify.helper.api.HelperResponse;
import lol.simeon.testify.helper.api.ItemSnapshot;
import lol.simeon.testify.helper.api.PlayerSnapshot;
import lol.simeon.testify.helper.session.HelperSession;
import lol.simeon.testify.junit.BotAssertionsKt;
import lol.simeon.testify.junit.TestifyContext;
import lol.simeon.testify.junit.TestifyExtension;
import lol.simeon.testify.junit.TestifyServer;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real-server IT porting the mineflayer ShopBot.js chest-shop creation flow to Testify.
 *
 * <p>For each shop in a grid, the bot:</p>
 * <ul>
 *   <li>{@code /clear} its inventory</li>
 *   <li>{@code /tp} to the shop location</li>
 *   <li>{@code /give} itself a netherite axe</li>
 *   <li>{@code /setblock air} any existing sign/chest at the location</li>
 *   <li>{@code /setblock chest} to place a chest</li>
 *   <li>{@code /give} itself the shop item</li>
 *   <li>Sneaks and interacts with the chest to start shop creation</li>
 *   <li>Chats the shop type, quantity, and price in response to plugin prompts</li>
 *   <li>Verifies the plugin confirms shop creation in chat</li>
 *   </ul>
 *
 * <p>This tier uses its own {@code target/testify-shopbot-server} work directory because
 * sharing a managed server's work directory across test classes on Windows causes file
 * locking errors (the plugin jar is held open by the running server). Each test class
 * cold-boots its own server.</p>
 *
 * <p>Testify 2.0.0 enforces a fixed 60s server startup window with no override hook. On
 * this machine a cold Paper 26.3 boot can exceed that window; a warm boot (work directory
 * already populated from a prior run) takes ~25-30s and passes comfortably. A CI run that
 * fails with "Server did not become ready within PT1M" on a cold checkout should simply
 * be re-run once.</p>
 *
 * <p>This tier only runs under the {@code -Pit} Maven profile: the profile supplies the
 * {@code testify-junit} dependency, registers {@code src/it/java} as a test source root,
 * and runs {@code *IT.java} classes through Failsafe with {@code shop.it.plugin.jar} and
 * {@code shop.it.accept.eula} system properties.</p>
 */
@TestifyServer(
        version = "26.3",
        serverBuild = "latest",
        plugins = {ShopPluginBotIT.PLUGIN_JAR},
        acceptEula = true,
        runOnce = true,
        workDir = "target/testify-shopbot-server",
        reportDir = "target/testify-artifacts",
        maxRam = "2G",
        serverProperties = {"level-type=minecraft:flat", "allow-nether=false"}
)
@ExtendWith(TestifyExtension.class)
class ShopPluginBotIT {

    /** Relative path of the packaged plugin jar, as seen from the Failsafe working directory. */
    static final String PLUGIN_JAR = "target/shop-core-1.12.0.jar";

    private static final Duration SHOP_CREATION_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration COMMAND_DELAY = Duration.ofMillis(50);
    private static final Duration MOVEMENT_DELAY = Duration.ofMillis(500);
    private static final Duration SHOP_CREATION_DELAY = Duration.ofMillis(500);
    private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration TRANSACTION_DELAY = Duration.ofMillis(500);
    private static final Duration CHAT_ASSERT_TIMEOUT = Duration.ofSeconds(10);

    private static final int GRID_SIZE = 4;
    private static final int SHOP_SPACING = 2;
    private static final int START_X = -100;
    private static final int START_Y = 56;
    private static final int START_Z = 0;

    private static final String[] SHOP_TYPES = {"sell", "buy"};
    private static final String[] SHOP_ITEMS = {
        "stone", "gold_ingot", "diamond", "emerald", "lapis_lazuli",
        "redstone", "coal", "iron_ingot", "copper_ingot", "wheat",
        "carrot", "potato"
    };

    @BeforeAll
    static void requirePackagedPluginJar() {
        boolean eulaApproved = Boolean.parseBoolean(System.getProperty("shop.it.accept.eula", "true"));
        Assumptions.assumeTrue(eulaApproved,
                "shop.it.accept.eula=false refuses managed server boots; skipping ShopBot ITs");

        String configuredJar = System.getProperty("shop.it.plugin.jar");
        Assumptions.assumeTrue(configuredJar != null,
                "shop.it.plugin.jar is not set; run the IT tier through the -Pit profile");
        Path providedJar = Path.of(configuredJar).toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isRegularFile(providedJar),
                () -> "packaged plugin jar not found at " + providedJar
                        + "; build it with '.\\mvnw.cmd -pl core -am -Pit package' first");

        Path annotatedJar = Path.of(PLUGIN_JAR).toAbsolutePath().normalize();
        Assumptions.assumeTrue(annotatedJar.equals(providedJar),
                () -> "@TestifyServer plugin path " + annotatedJar + " does not match the failsafe-provided jar "
                        + providedJar + "; update PLUGIN_JAR or run Failsafe from the core module directory");
    }

    @Test
    void botCreatesShopGrid(TestifyContext context) {
        MinecraftBot bot = context.connectBot("shopbot", "en_us");
        BotAssertionsKt.shouldBeConnected(bot, SHOP_CREATION_TIMEOUT);

        // Op the bot so /tp, /give, /clear, /setblock succeed on the managed server
        HelperResponse op = context.getHelper().dispatchConsoleCommand("op shopbot");
        assertTrue(op.getSuccess(), "bot must be opped to run shop-creation commands");

        int shopCount = 0;
        for (int gridZ = 0; gridZ < GRID_SIZE; gridZ++) {
            for (int gridX = 0; gridX < GRID_SIZE; gridX++) {
                int x = START_X + (gridX * SHOP_SPACING);
                int z = START_Z + (gridZ * SHOP_SPACING);
                String shopType = SHOP_TYPES[(gridX + gridZ) % 2];
                String shopItem = SHOP_ITEMS[(gridX + gridZ * GRID_SIZE) % SHOP_ITEMS.length];

                createShop(bot, context, shopItem, shopType, 1, 1, x, START_Y, z, "shopbot");
                shopCount++;
            }
        }

        assertEquals(GRID_SIZE * GRID_SIZE, shopCount);
    }

    private void createShop(MinecraftBot bot, TestifyContext context, String item,
                            String shopType, int quantity, int price, int x, int y, int z, String botName) {
        int signZ = z - 1;
        int playerZ = z - 1;

        bot.command("clear");
        sleep(COMMAND_DELAY);

        bot.command("tp " + x + " " + y + " " + playerZ);
        sleep(MOVEMENT_DELAY);

        bot.command("give " + botName + " minecraft:netherite_axe 1");
        sleep(COMMAND_DELAY);

        bot.command("setblock " + x + " " + y + " " + signZ + " air");
        sleep(COMMAND_DELAY);
        bot.command("setblock " + x + " " + y + " " + z + " air");
        sleep(COMMAND_DELAY);

        bot.command("setblock " + x + " " + y + " " + z + " chest");
        sleep(COMMAND_DELAY);

        bot.command("clear");
        sleep(COMMAND_DELAY);
        bot.command("give " + botName + " minecraft:" + item + " 1");
        sleep(COMMAND_DELAY);

        bot.setSneaking(true);
        sleep(COMMAND_DELAY);
        // Left-click/hit the chest with item in hand (START_DESTROY + STOP_DESTROY packets),
        // matching ShopCreationListener's LEFT_CLICK_BLOCK hitChest flow.
        bot.breakBlock(new BlockPosition(x, y, z), BlockFace.UP);
        sleep(COMMAND_DELAY);
        bot.setSneaking(false);
        sleep(COMMAND_DELAY);

        bot.chat(shopType);
        sleep(COMMAND_DELAY);
        bot.chat(String.valueOf(quantity));
        sleep(COMMAND_DELAY);
        bot.chat(String.valueOf(price));
        sleep(SHOP_CREATION_DELAY);

        // The plugin confirms: "You have created a shop that sells/buys [item](s)."
        BotAssertionsKt.shouldReceiveChatContaining(bot, "created a shop", SHOP_CREATION_TIMEOUT);
    }

    private void sleep(Duration d) {
        try {
            // Real-time pacing between bot protocol actions; condition waits
            // are BotAssertions' timeout polling, not sleeps.
            // ast-grep-ignore: test-no-thread-sleep
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * End-to-end SELL shop purchase: owner creates SELL shop, stocks chest,
     * buyer funds emeralds, right-clicks sign, verifies chat + inventory deltas.
     * <p>
     * Uses two bots because shop creators cannot transact at their own shops
     * (useOwnShop is disabled by default).
     */
    @Test
    @Tag("real-server")
    @Order(20)
    @TestifyServer(paperVersion = "26.3")
    void botCompletesSellShopTransaction(TestifyContext context) {
        String ownerName = "shopowner";
        String buyerName = "shopbuyer";
        String item = "stone";
        int chestX = 100;
        int chestY = 64;
        int chestZ = 100;
        int signZ = chestZ - 1; // wall sign at (x, y, z-1) facing NORTH
        int quantityPerClick = 8; // amount per transaction
        int pricePerUnit = 4;     // 4 emeralds per 8 stone = 0.5 emerald/stone, but ITEM currency charges per stack

        // === Owner bot: create SELL shop ===
        MinecraftBot owner = context.connectBot(ownerName, "en_us");
        context.getAssertions().shouldBeConnected(owner, CONNECTION_TIMEOUT);
        owner.command("clear");
        sleep(COMMAND_DELAY);
        owner.command("tp " + chestX + " " + chestY + " " + signZ);
        sleep(MOVEMENT_DELAY);

        createShop(owner, context, item, "sell", quantityPerClick, pricePerUnit,
                chestX, chestY, chestZ, ownerName);

        // Stock the chest: openChest + placeItemInChest (initializeShop only sets ItemStack, not chest contents)
        owner.command("give " + ownerName + " minecraft:" + item + " 64");
        sleep(COMMAND_DELAY);
        owner.openChest(new BlockPosition(chestX, chestY, chestZ), BlockFace.UP, Hand.MAIN_HAND);
        sleep(COMMAND_DELAY);
        // placeItemInChest(hotbarSlot, chestSlot) - put stone in chest slot 0
        owner.placeItemInChest(0, 0);
        sleep(COMMAND_DELAY);
        owner.close(); // close inventory, chest contents persist

        // === Buyer bot: fund emeralds and transact ===
        MinecraftBot buyer = context.connectBot(buyerName, "en_us");
        context.getAssertions().shouldBeConnected(buyer, CONNECTION_TIMEOUT);
        buyer.command("clear");
        sleep(COMMAND_DELAY);
        // Give enough emeralds for multiple purchases
        buyer.command("give " + buyerName + " minecraft:emerald 32");
        sleep(COMMAND_DELAY);
        buyer.command("tp " + chestX + " " + chestY + " " + signZ);
        sleep(MOVEMENT_DELAY);

        // Snapshot buyer inventory before
        HelperSession helper = context.getHelper();
        PlayerSnapshot buyerBefore = helper.player(buyerName);
        Map<Integer, lol.simeon.testify.helper.api.ItemSnapshot> invBefore = buyerBefore.getInventory().getItems();

        // Right-click the sign (interactBlock with MAIN_HAND) - sign is at (x, y, z-1) facing NORTH
        // Player stands at sign position (x, y, z-1) looking at sign; right-click triggers TRANSACT
        buyer.interactBlock(new BlockPosition(chestX, chestY, signZ), BlockFace.NORTH, Hand.MAIN_HAND);
        sleep(TRANSACTION_DELAY);

        // Assert chat message: "You bought 8 Stone(s) from shopowner for 4 Emerald."
        // Use case-insensitive contains to avoid price/currency-name formatting brittleness
        context.getAssertions().shouldReceiveChatContaining(buyer, "You bought", CHAT_ASSERT_TIMEOUT);
        context.getAssertions().shouldReceiveChatContaining(buyer, item, CHAT_ASSERT_TIMEOUT);

        // Snapshot buyer inventory after
        PlayerSnapshot buyerAfter = helper.player(buyerName);
        Map<Integer, lol.simeon.testify.helper.api.ItemSnapshot> invAfter = buyerAfter.getInventory().getItems();

        // Verify inventory deltas: -price emeralds, +quantity stone
        // Find emerald and stone counts
        long emeraldBefore = invBefore.values().stream()
                .filter(i -> i.getMaterial().equals("EMERALD"))
                .mapToLong(ItemSnapshot::getAmount)
                .sum();
        long stoneBefore = invBefore.values().stream()
                .filter(i -> i.getMaterial().equals("STONE"))
                .mapToLong(ItemSnapshot::getAmount)
                .sum();
        long emeraldAfter = invAfter.values().stream()
                .filter(i -> i.getMaterial().equals("EMERALD"))
                .mapToLong(ItemSnapshot::getAmount)
                .sum();
        long stoneAfter = invAfter.values().stream()
                .filter(i -> i.getMaterial().equals("STONE"))
                .mapToLong(ItemSnapshot::getAmount)
                .sum();

        assertEquals(emeraldBefore - pricePerUnit, emeraldAfter,
                "Buyer should lose " + pricePerUnit + " emerald(s)");
        assertEquals(stoneBefore + quantityPerClick, stoneAfter,
                "Buyer should gain " + quantityPerClick + " stone(s)");

        // Cleanup
        owner.close();
        buyer.close();
    }
}
