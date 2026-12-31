package com.theflood424k.shoprevanced.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import lol.simeon.testify.client.bot.MinecraftBot;
import lol.simeon.testify.core.model.StatusResponse;
import lol.simeon.testify.helper.api.HelperResponse;
import lol.simeon.testify.helper.session.HelperSession;
import lol.simeon.testify.junit.BotAssertionsKt;
import lol.simeon.testify.junit.ServerConsoleAssertionsKt;
import lol.simeon.testify.core.bot.BotTranscript;
import lol.simeon.testify.junit.TestifyContext;
import lol.simeon.testify.junit.TestifyExtension;
import lol.simeon.testify.junit.TestifyServer;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real-server smoke tier for Shop: boots a genuine Paper server managed by the Testify
 * harness (lol.simeon:testify-junit 2.0.0), installs the freshly packaged plugin jar, and
 * verifies the plugin reaches the ENABLED state and answers a smoke command from a live
 * protocol client.
 *
 * <p>This tier only runs under the {@code -Pit} Maven profile: the profile supplies the
 * {@code testify-junit} dependency, registers {@code src/it/java} as a test source root
 * (build-helper), and runs {@code *IT.java} classes through Failsafe with
 * {@code shop.it.plugin.jar} and {@code shop.it.accept.eula} system properties. The default
 * build resolves neither the toolkit nor this source root, so it never boots a server.</p>
 *
 * <p>Server fixture decisions (all verified against the testify-junit 2.0.0 bytecode):</p>
 * <ul>
 *   <li>{@code runOnce = true} makes the extension cache one {@code ManagedServer} in the
 *       root JUnit extension store keyed by the resolved fixture config, so the two test
 *       methods in this class share a single server boot instead of one boot per method.</li>
 *   <li>{@code workDir} points outside the harness' post-success cleanup roots
 *       ({@code build/testify-server} and {@code java.io.tmpdir}/testify-*). The harness
 *       deletes a successful shared work directory after each test without error handling,
 *       which would race the still-running shared server's open log/plugin files on Windows.
 *       Keeping the work directory in {@code target/} (git-ignored) sidesteps that.</li>
 *   <li>{@code reportDir} moves the harness' test artifacts (server log copies, helper
 *       event stream, startup failure forensics) under {@code target/} too; the 2.0.0
 *       default is {@code build/testify-artifacts} relative to the module directory, which
 *       is not covered by the build's gitignore and would litter the working tree.</li>
 *   <li>{@code acceptEula = true} is a compile-time annotation constant because the harness
 *       refuses to boot a managed server without accepted EULA. The runtime gate in
 *       {@link #requirePackagedPluginJar()} honors the {@code shop.it.accept.eula=false}
 *       refusal switch by aborting the class (skipped, not failed) before any boot.</li>
 *   <li>{@code serverProperties} entries are {@code key=value} strings written into the
 *       managed server's {@code server.properties}; a flat world keeps overworld generation
 *       cheap and {@code allow-nether=false} is set as belt-and-braces against nether/end
 *       work (observed Paper 26.3 still prepares all three spawn areas, so the saving is
 *       modest). These cannot make the very first boot deterministic: the harness enforces
 *       a fixed 60s startup window with no override hook in 2.0.0, and a cold checkout must
 *       also absorb the first-run Paper download and vanilla patch inside that window, so
 *       the first boot can lose the readiness race by a sub-second margin. Because
 *       {@code workDir} persists under {@code target/}, every subsequent boot takes ~25-30s
 *       and the window is comfortable; a CI run that fails with "Server did not become
 *       ready within PT1M" on a cold checkout should simply be re-run once.</li>
 *   <li>The harness writes {@code online-mode=false} for managed servers by default, which
 *       is what allows Testify's offline protocol bots to join.</li>
 * </ul>
 *
 * <p>The {@code testify.version} system property, when set, overrides the annotation's
 * {@code version} at runtime; {@code serverBuild = "latest"} resolves the newest stable
 * Paper build for that version.</p>
 */
@TestifyServer(
        version = "26.3",
        serverBuild = "latest",
        plugins = {ShopPluginBootIT.PLUGIN_JAR},
        acceptEula = true,
        runOnce = true,
        workDir = "target/testify-smoke-server",
        reportDir = "target/testify-artifacts",
        maxRam = "2G",
        serverProperties = {"level-type=minecraft:flat", "allow-nether=false"}
)
@ExtendWith(TestifyExtension.class)
class ShopPluginBootIT {

    /**
     * Relative path of the packaged plugin jar, as seen from the Failsafe working directory
     * (the {@code core} module directory). The harness resolves plugin entries with
     * {@code Path.of(...)} against the JVM working directory and copies them into the
     * managed server's {@code plugins} folder.
     */
    static final String PLUGIN_JAR = "target/shop-core-1.12.0.jar";

    /**
     * Fragment of the Bukkit enable log line for this plugin. The plugin registers under the
     * name "Shop" (core/src/main/resources/plugin.yml), so Paper logs
     * "[Shop] Enabling Shop v&lt;version&gt;"; the version is deliberately excluded from the
     * fragment.
     */
    private static final String ENABLE_LOG_FRAGMENT = "Enabling Shop";

    /**
     * Fragment of the player chat response to "/shop list". The command handler answers with
     * the "list_output_total" message ("There are [total shops] shops registered on the
     * server.", core/src/main/resources/chatConfig.yml). The fragment avoids color codes and
     * the shop count so it stays stable regardless of formatting or placeholder values.
     */
    private static final String SHOP_LIST_CHAT_FRAGMENT = "shops registered on the server";

    /** Timeout for retry-aware assertions against the already-buffered boot log. */
    private static final Duration BOOT_LOG_TIMEOUT = Duration.ofSeconds(30);

    /** Timeout for protocol-level bot interactions (join, command, chat round trip). */
    private static final Duration PROTOCOL_TIMEOUT = Duration.ofSeconds(20);

    /**
     * Guards the whole tier on conditions Testify can only express as runtime values:
     * the orchestrator-approved EULA switch ({@code shop.it.accept.eula}) and the packaged
     * plugin jar ({@code shop.it.plugin.jar}). Unmet conditions abort the class, which JUnit
     * reports as skipped tests rather than failures, and prevent the extension from ever
     * downloading or booting a server.
     *
     * <p>Annotation attributes are compile-time constants, so the EULA approval and the
     * plugin path cannot read these properties directly; the {@code @TestifyServer} constant
     * records the approved default and this method enforces the runtime gate.</p>
     */
    @BeforeAll
    static void requirePackagedPluginJar() {
        boolean eulaApproved = Boolean.parseBoolean(System.getProperty("shop.it.accept.eula", "true"));
        Assumptions.assumeTrue(eulaApproved,
                "shop.it.accept.eula=false refuses managed server boots; skipping real-server smoke ITs");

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

    /**
     * The managed server must boot with the Shop plugin installed and enabled: the harness
     * only returns from startup after the "Done (...)" readiness line, a protocol status ping
     * must answer, the Bukkit enable log entry for "Shop" must be in the captured console
     * log, and the Testify helper plugin (which loads inside the same plugin manager) must
     * accept a console command dispatch.
     */
    @Test
    void serverBootsWithShopPluginEnabled(TestifyContext context) {
        StatusResponse status = context.status();
        assertNotNull(status, "a protocol status ping must answer once the managed server is booted");
        assertNotNull(status.getVersion(), "the status response must report a server version");

        ServerConsoleAssertionsKt.shouldLogContaining(context.getConsole(), ENABLE_LOG_FRAGMENT, BOOT_LOG_TIMEOUT);

        HelperResponse dispatch = context.getHelper().dispatchConsoleCommand("shop list");
        assertTrue(dispatch.getSuccess(),
                "the Testify helper plugin must be live to relay console commands on the same server");
    }

    /**
     * A protocol bot must join the live server, run the "/shop list" smoke command, and
     * receive the plugin's chat response. {@code connectBot} blocks until the player is
     * visible server-side and the chat assertion retries until the fragment arrives (or the
     * timeout expires), so no polling or sleeps are needed here.
     */
    @Test
    void botReceivesShopListChatResponse(TestifyContext context) {
        MinecraftBot bot = context.connectBot("smokebot", "en_us");
        BotAssertionsKt.shouldBeConnected(bot, PROTOCOL_TIMEOUT);

        bot.command("shop list");

        BotAssertionsKt.shouldReceiveChatContaining(bot, SHOP_LIST_CHAT_FRAGMENT, PROTOCOL_TIMEOUT);
    }

    /**
     * A non-op player running a privileged Shop command must receive a "not_authorized"
     * message. The plugin gates shop.reload (and all shop.* admin commands) behind
     * shop.admin permission, which defaults to op. Revoking op from a joined bot and
     * issuing "shop reload" verifies the permission gate is enforced at runtime.
     */
    @Test
    void nonOpPlayerReceivesNotAuthorizedOnShopReload(TestifyContext context) {
        String playerName = "regularplayer";
        MinecraftBot bot = context.connectBot(playerName, "en_us");
        BotAssertionsKt.shouldBeConnected(bot, PROTOCOL_TIMEOUT);

        // Ensure the player is not op (default for connectBot is non-op)
        HelperSession helper = context.getHelper();
        helper.revokePermission(playerName, "shop.admin");

        bot.command("shop reload");

        // The plugin sends the "not_authorized" message from chatConfig.yml when
        // the sender lacks the required permission
        BotAssertionsKt.shouldReceiveChatContaining(bot, "not_authorized", PROTOCOL_TIMEOUT);

        bot.close();
    }

    /**
     * Console command battery: dispatches a sequence of Shop admin commands via the
     * Testify helper plugin and verifies each produces expected console output. This
     * exercises the command handlers without requiring a protocol bot, and provides
     * transcript coverage for the console path.
     */
    @Test
    void consoleCommandsProduceExpectedOutput(TestifyContext context) {
        HelperSession helper = context.getHelper();

        // shop list
        HelperResponse list = helper.dispatchConsoleCommand("shop list");
        assertTrue(list.getSuccess(), "shop list must succeed from console");
        assertTrue(list.getMessage().contains("shops registered on the server"),
                "shop list output must contain the shop count fragment");

        // shop currency
        HelperResponse currency = helper.dispatchConsoleCommand("shop currency");
        assertTrue(currency.getSuccess(), "shop currency must succeed from console");
        // currency command replies with current currency config; at minimum verify no error
        assertNotNull(currency.getMessage());

        // shop reload
        HelperResponse reload = helper.dispatchConsoleCommand("shop reload");
        assertTrue(reload.getSuccess(), "shop reload must succeed from console");
        assertTrue(reload.getMessage().contains("reloaded"),
                "shop reload output must confirm reload completion");
    }

    /**
     * Bot transcript assertions: connect a bot, have it run a command, then inspect
     * the BotTranscript for the expected event types and content. Verifies the
     * transcript capture works and provides a model for richer interaction tests.
     */
    @Test
    void botTranscriptCapturesCommandAndResponse(TestifyContext context) {
        String playerName = "transcriptbot";
        MinecraftBot bot = context.connectBot(playerName, "en_us");
        BotAssertionsKt.shouldBeConnected(bot, PROTOCOL_TIMEOUT);

        bot.command("shop list");

        BotTranscript transcript = bot.getTranscript();
        // Verify the command was sent
        assertTrue(transcript.containsMessage(lol.simeon.testify.core.model.BotEventType.COMMAND_SENT, "shop list", true),
                "transcript must contain the sent command");
        // Verify a chat response was received (fragment-based, case-insensitive)
        assertTrue(transcript.containsMessage(lol.simeon.testify.core.model.BotEventType.CHAT_RECEIVED, "shops registered on the server", false),
                "transcript must contain the shop list chat response fragment");

        bot.close();
    }
}
