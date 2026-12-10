package com.theflood424k.shoprevanced.it;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import lol.simeon.testify.client.bot.MinecraftBot;
import lol.simeon.testify.core.model.StatusResponse;
import lol.simeon.testify.helper.api.HelperResponse;
import lol.simeon.testify.junit.BotAssertionsKt;
import lol.simeon.testify.junit.ServerConsoleAssertionsKt;
import lol.simeon.testify.junit.TestifyContext;
import lol.simeon.testify.junit.TestifyExtension;
import lol.simeon.testify.junit.TestifyServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real-server smoke tier for Shop on DivineMC: boots a genuine DivineMC server jar through
 * the Testify harness (lol.simeon:testify-junit 2.0.0) from a pre-warmed local jar, installs
 * the freshly packaged plugin jar, and verifies the plugin reaches the ENABLED state and
 * answers a smoke command from a live protocol client. DivineMC is a Paper fork, so it is
 * declared with the harness' {@code PAPER} platform: the 2.0.0 launch command builder has no
 * platform-specific branches and the server directory preparer only special-cases VELOCITY,
 * so Paper semantics apply unchanged to a fork.
 *
 * <p>This tier only runs under the {@code -Pit} Maven profile: the profile supplies the
 * {@code testify-junit} dependency, registers {@code src/it/java} as a test source root
 * (build-helper), and runs {@code *IT.java} classes through Failsafe with
 * {@code shop.it.plugin.jar} and {@code shop.it.accept.eula} system properties. The default
 * build resolves neither the toolkit nor this source root, so it never boots a server.</p>
 *
 * <p>{@code serverJar} forensics (verified against the testify-junit and testify-server-harness
 * 2.0.0 bytecode): the junit-side {@code AnnotationConfigResolver} converts a non-blank
 * {@code serverJar()} annotation value via {@code Path.of(...)} and the harness'
 * {@code DefaultServerArtifactResolver} returns that path directly when
 * {@code Files.isRegularFile} holds, without consulting the download providers, the HTTP
 * client, or Testify's {@code build/testify-cache} directory. A non-regular file fails fast
 * with {@code IllegalArgumentException}. {@code downloadServer = false} is recorded for
 * intent only: in 2.0.0 no harness code reads the flag, a non-blank {@code serverJar} alone
 * bypasses the download path.</p>
 *
 * <p>Version selection mechanism: annotation attributes are compile-time constants, so the
 * {@code serverJar} annotation value cannot read a system property. This tier instead points
 * the annotation at a fixed staged path inside {@code target/} and copies the selected jar
 * onto it in {@link #requireDivineMcJar()} before the extension boots (the 2.0.0 extension
 * implements no {@code BeforeAllCallback}, so the copy always precedes the first boot).
 * The platform smoke matrix is parameterized by running this IT once per supported version
 * with {@code -Dshop.it.divinemc.jar=<path>} (Failsafe CWD is the {@code core} module
 * directory; relative values resolve against it, absolute values are used as-is). A stamp
 * file in the persistent work directory records the staged jar, and a version switch wipes
 * the work directory so the next boot never attempts a vanilla world downgrade between
 * DivineMC 26.2 and 26.3.</p>
 *
 * <p>Skip semantics: when {@code shop.it.divinemc.jar} is unset the tier falls back to the
 * user-home smoke cache; when the resolved path is missing or not a regular file (fresh
 * environment, bogus path, cache not pre-warmed), {@link #requireDivineMcJar()} aborts the
 * class via JUnit assumptions, which Failsafe reports as skipped tests rather than failures.
 * {@code shop.it.accept.eula=false} refuses the boot the same way. A plain assumption gate
 * in {@code @BeforeAll} was preferred over {@code @EnabledIfSystemProperty} so that the
 * default cache path stays reachable without CI having to set the property, and so the
 * existence check (not mere presence of the property) decides the skip.</p>
 *
 * <p>The harness enforces a fixed 60s startup window with no override hook in 2.0.0. A cold
 * DivineMC work directory must absorb the paperclip vanilla patch inside that window, so a
 * first boot can lose the readiness race by a sub-second margin; a run that fails with
 * "Server did not become ready within PT1M" on a cold work directory should simply be
 * re-run once (the persistent, target-anchored work directory makes every later boot warm).</p>
 *
 * <p>The {@code version} attribute is cosmetic in {@code serverJar} mode (it feeds only
 * download resolution and report/MOTD labels), so this tier re-labels it from the staged
 * jar's file name ({@code divinemc-<version>-<suffix>.jar}) via the harness' only system
 * property hook, {@code testify.version}, unless that property is already set. The property
 * is restored in {@code @AfterAll} because Failsafe may run other IT classes in the same
 * reused JVM ({@code forkCount=1}, {@code reuseForks=true}).</p>
 */
@TestifyServer(
        version = "26.3",
        serverBuild = "local",
        plugins = {DivineMcSmokeIT.PLUGIN_JAR},
        serverJar = DivineMcSmokeIT.SERVER_JAR_STAGE,
        downloadServer = false,
        acceptEula = true,
        runOnce = true,
        workDir = DivineMcSmokeIT.WORK_DIR,
        reportDir = "target/testify-divinemc-artifacts",
        maxRam = "2G",
        serverProperties = {"level-type=minecraft:flat", "allow-nether=false"}
)
@ExtendWith(TestifyExtension.class)
class DivineMcSmokeIT {

    /**
     * System property selecting the DivineMC server jar to stage and boot, e.g.
     * {@code -Dshop.it.divinemc.jar=<abs path>\divinemc-26.2-3.jar}. The platform smoke
     * matrix runs this IT once per supported DivineMC version with this property.
     */
    private static final String DIVINE_JAR_SYSPROP = "shop.it.divinemc.jar";

    /**
     * Fallback DivineMC jar location: the sha256-verified pre-warm cache under the user home.
     * The newest supported version is the default so a bare {@code -Pit} run without CI
     * wiring still exercises the tier whenever the cache exists.
     */
    private static Path defaultDivineJar() {
        return Path.of(System.getProperty("user.home"), ".cache", "shop-it", "servers", "divinemc-26.3-11.jar");
    }

    /**
     * Relative path of the packaged plugin jar, as seen from the Failsafe working directory
     * (the {@code core} module directory). The harness resolves plugin entries with
     * {@code Path.of(...)} against the JVM working directory and copies them into the
     * managed server's {@code plugins} folder.
     */
    static final String PLUGIN_JAR = "target/shop-core-1.12.0.jar";

    /**
     * Fixed staged server jar path handed to {@code @TestifyServer(serverJar = ...)}. It sits
     * under {@code target/} (git-ignored) and is populated by {@link #requireDivineMcJar()}
     * with the {@link #DIVINE_JAR_SYSPROP}-selected jar before the first boot.
     */
    static final String SERVER_JAR_STAGE = "target/divinemc-server.jar";

    /**
     * Persistent server work directory, anchored under {@code target/} like
     * {@link ShopPluginBootIT}'s: the harness deletes a successful shared work directory
     * after each test without error handling, which would race the still-running shared
     * server's open files on Windows, and only guards its own default roots — a
     * {@code target/} location sidesteps both problems.
     */
    static final String WORK_DIR = "target/testify-divinemc-server";

    /** Marker file inside the work directory recording the staged jar's identity. */
    private static final String STAMP_FILE_NAME = ".divinemc-stamp";

    /**
     * File name pattern of the pre-warmed DivineMC cache jars, used to re-label the harness'
     * {@code version} at runtime ({@code testify.version}). The suffix after the version is
     * free-form (a numeric build as in {@code divinemc-26.2-19.jar} or a CI tag as in
     * {@code divinemc-26.2-ci.jar}), so CI cache names re-label the version too.
     */
    private static final Pattern DIVINE_JAR_FILE_NAME =
            Pattern.compile("^divinemc-(\\d+\\.\\d+)-[A-Za-z0-9._-]+\\.jar$");

    /** Fragment of the Bukkit enable log line for this plugin ("[Shop] Enabling Shop ..."). */
    private static final String ENABLE_LOG_FRAGMENT = "Enabling Shop";

    /**
     * Fragment of the player chat response to "/shop list" ("There are [total] shops
     * registered on the server.", core/src/main/resources/chatConfig.yml). The fragment
     * avoids color codes and the shop count so it stays stable regardless of formatting.
     */
    private static final String SHOP_LIST_CHAT_FRAGMENT = "shops registered on the server";

    /** Timeout for retry-aware assertions against the already-buffered boot log. */
    private static final Duration BOOT_LOG_TIMEOUT = Duration.ofSeconds(30);

    /** Timeout for protocol-level bot interactions (join, command, chat round trip). */
    private static final Duration PROTOCOL_TIMEOUT = Duration.ofSeconds(20);

    /** Whether this class set the {@code testify.version} label and must clear it again. */
    private static boolean relabelledVersion;

    /**
     * Guards the whole tier on conditions Testify can only express as runtime values and
     * stages the selected DivineMC jar onto the annotation's fixed {@code serverJar} path:
     * <ol>
     *   <li>the orchestrator-approved EULA switch ({@code shop.it.accept.eula});</li>
     *   <li>the packaged plugin jar ({@code shop.it.plugin.jar});</li>
     *   <li>the {@code @TestifyServer} wiring still matches the constants this method drives;</li>
     *   <li>the {@link #DIVINE_JAR_SYSPROP}-selected DivineMC jar (missing or bogus paths
     *       abort the class as skipped, never as failed);</li>
     *   <li>the staged copy plus a work-directory stamp so a version switch rebuilds the
     *       work directory instead of booting against a foreign world.</li>
     * </ol>
     */
    @BeforeAll
    static void requireDivineMcJar() throws IOException {
        boolean eulaApproved = Boolean.parseBoolean(System.getProperty("shop.it.accept.eula", "true"));
        Assumptions.assumeTrue(eulaApproved,
                "shop.it.accept.eula=false refuses managed server boots; skipping real-server smoke ITs");

        String configuredPluginJar = System.getProperty("shop.it.plugin.jar");
        Assumptions.assumeTrue(configuredPluginJar != null,
                "shop.it.plugin.jar is not set; run the IT tier through the -Pit profile");
        Path pluginJar = Path.of(configuredPluginJar).toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isRegularFile(pluginJar),
                () -> "packaged plugin jar not found at " + pluginJar
                        + "; build it with '.\\mvnw.cmd -pl core -am -Pit package' first");

        TestifyServer wiring = DivineMcSmokeIT.class.getAnnotation(TestifyServer.class);
        Assumptions.assumeTrue(wiring != null && SERVER_JAR_STAGE.equals(wiring.serverJar())
                        && !wiring.downloadServer() && wiring.acceptEula(),
                "@TestifyServer wiring diverged from the constants requireDivineMcJar drives");

        String configuredDivineJar = System.getProperty(DIVINE_JAR_SYSPROP,
                defaultDivineJar().toAbsolutePath().normalize().toString());
        Path divineJar = Path.of(configuredDivineJar).toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isRegularFile(divineJar),
                () -> "DivineMC server jar not found at " + divineJar
                        + "; pre-warm the smoke cache or pass -D" + DIVINE_JAR_SYSPROP + "=<path to divinemc jar>");

        relabelVersionFrom(divineJar.getFileName().toString());

        Path workDirectory = Path.of(WORK_DIR).toAbsolutePath().normalize();
        Path stagedJar = Path.of(SERVER_JAR_STAGE).toAbsolutePath().normalize();
        Path stamp = workDirectory.resolve(STAMP_FILE_NAME);
        String stampFingerprint = divineJar.getFileName() + ":" + Files.size(divineJar);
        boolean foreignWorkDirectory = !Files.isRegularFile(stamp)
                || !stampFingerprint.equals(Files.readString(stamp).trim());
        if (foreignWorkDirectory) {
            deleteRecursively(workDirectory);
        }
        Files.createDirectories(workDirectory);
        Files.copy(divineJar, stagedJar, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(stamp, stampFingerprint);
        assertTrue(Files.isRegularFile(stagedJar),
                "the staged DivineMC jar must be a regular file before the harness boots it");
    }

    /**
     * Restores the {@code testify.version} label override so other IT classes running later
     * in the same reused Failsafe JVM resolve their own annotation versions.
     */
    @AfterAll
    static void restoreVersionLabel() {
        if (relabelledVersion) {
            System.clearProperty("testify.version");
            relabelledVersion = false;
        }
    }

    /**
     * Re-labels the harness' {@code version} from the staged jar's file name via
     * {@code testify.version}, the only system property hook in the 2.0.0 toolchain, but
     * never clobbers an explicit value and only stores the prior value when it actually
     * changes anything.
     */
    private static void relabelVersionFrom(String jarFileName) {
        Matcher divineName = DIVINE_JAR_FILE_NAME.matcher(jarFileName);
        if (!divineName.matches() || System.getProperty("testify.version") != null) {
            return;
        }
        System.setProperty("testify.version", divineName.group(1));
        relabelledVersion = true;
    }

    /**
     * Deletes a directory tree, most-recent entry first, so a version switch never boots a
     * DivineMC server against a world created by another version.
     */
    private static void deleteRecursively(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(
                            "Failed to remove stale DivineMC work directory entry " + path
                                    + "; stop any server still running from an earlier IT run",
                            e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to walk stale DivineMC work directory " + root, e);
        }
    }

    /**
     * The managed DivineMC server must boot with the Shop plugin installed and enabled: the
     * harness only returns from startup after the "Done (...)" readiness line, a protocol
     * status ping must answer, the Bukkit enable log entry for "Shop" must be in the
     * captured console log, and the Testify helper plugin must accept a console command
     * dispatch on the same server.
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
     * A protocol bot must join the live DivineMC server, run the "/shop list" smoke command,
     * and receive the plugin's chat response. {@code connectBot} blocks until the player is
     * visible server-side and the chat assertion retries until the fragment arrives (or the
     * timeout expires), so no polling or sleeps are needed here.
     */
    @Test
    void botReceivesShopListChatResponse(TestifyContext context) {
        MinecraftBot bot = context.connectBot("divinebot", "en_us");
        BotAssertionsKt.shouldBeConnected(bot, PROTOCOL_TIMEOUT);

        bot.command("shop list");

        BotAssertionsKt.shouldReceiveChatContaining(bot, SHOP_LIST_CHAT_FRAGMENT, PROTOCOL_TIMEOUT);
    }
}
