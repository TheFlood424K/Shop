/**
 * =============================================================================
 *                                ShopRevancedLogger Class
 * =============================================================================
 *
 * The `ShopRevancedLogger` class extends the standard {@link Logger} provided by Bukkit,
 * offering a customized logging system tailored specifically for ShopRevanced
 * This enhanced logger introduces additional log levels to provide
 * server operators and developers with granular control over the verbosity and
 * detail of log outputs, facilitating effective monitoring and debugging.
 *
 * ## Logging Levels
 *
 * The logger defines the following custom log levels, in addition to the standard
 * Java logging levels (`SEVERE`, `WARNING`, `INFO`), ordered from highest to
 * lowest severity:
 *
 * 1. **SEVERE**
 *    - **Purpose**: Captures critical errors that prevent the plugin from
 *      functioning correctly.
 *    - **Use Cases**:
 *      - Plugin failed to initialize due to missing dependencies.
 *      - Critical data corruption or inability to access essential resources.
 *
 * 2. **WARNING**
 *    - **Purpose**: Highlights potential issues that may not immediately affect
 *      functionality but could lead to problems if unaddressed.
 *    - **Use Cases**:
 *      - Attempt to create a ShopRevanced with invalid parameters.
 *      - Deprecated API usage or conflicts with other plugins.
 *
 * 3. **INFO**
 *    - **Purpose**: Provides general informational messages about the plugin’s
 *      operations, typically logged during startup and shutdown.
 *    - **Use Cases**:
 *      - *"ChestShop plugin enabled successfully."*
 *      - *"Loaded 25 shops from the database."*
 *
 * 4. **NOTICE**
 *    - **Purpose**: Records significant but non-critical events that operators
 *      might want to monitor.
 *    - **Use Cases**:
 *      - A ShopRevanced has been successfully created or deleted.
 *      - Major configuration changes applied.
 *
 * 5. **HELPFUL**
 *    - **Purpose**: Logs important in-game events related to ShopRevanced operations,
 *      aiding in tracking player interactions and transactions.
 *    - **Use Cases**:
 *      - *"Transaction: Player A sold 5 diamonds to Player B for 100 coins."*
 *      - *"Player 'Steve' created a new ShopRevanced at location (100, 64, 200)."*
 *
 * 6. **DEBUG**
 *    - **Purpose**: Provides detailed information useful for debugging specific
 *      components or functionalities within the plugin.
 *    - **Use Cases**:
 *      - *"Processing transaction: Player A buys 10 apples from Player B."*
 *      - *"Loading ShopRevanced data for player 'Alex'."*
 *
 * 7. **TRACE**
 *    - **Purpose**: Offers an intermediary level of verbosity between `DEBUG` and
 *      `SPAM`, capturing step-by-step execution details without flooding the logs.
 *    - **Use Cases**:
 *      - *"Entering method `createShop` with parameters: player=Steve, location=(100,64,200)."*
 *      - *"Validating ShopRevanced parameters for player Alex."*
 *
 * 8. **SPAM**
 *    - **Purpose**: The most verbose log level, intended for deep diagnostics
 *      and capturing every minor operation or event.
 *    - **Use Cases**:
 *      - *"Player 'Steve' accessed ShopRevanced inventory at (100, 64, 200)."*
 *      - *"Detailed player command processing logs."*
 *
 * ## Configuration
 *
 * Server operators can configure the desired log level via the `config.yml` file:
 *
 * ```yaml
 * logging:
 *   level: INFO  # Options: SEVERE, WARNING, INFO, NOTICE, HELPFUL, DEBUG, TRACE, SPAM
 * ```
 *
 * Setting a higher log level (e.g., `INFO`) ensures that only the most critical
 * items are logged, while lower levels (e.g., `SPAM`) provide exhaustive
 * details for in-depth troubleshooting.
 *
 * ## Best Practices
 *
 * - **Consistent Usage**: Maintain consistency in log level assignments across
 *   the plugin to facilitate easier log management and interpretation.
 */
package com.theflood424k.shoprevanced.util;

import com.theflood424k.shoprevanced.ShopRevanced;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Plugin logger extending {@link Logger} with extra verbosity levels (NOTICE, HELPFUL,
 * DEBUG, TRACE, SPAM, HYPER), ANSI console coloring, and level-filtered helpers. The
 * active level and color toggle are applied from {@code config.yml} ({@code logLevel},
 * {@code enableLogColor}) whenever the plugin reloads its configuration.
 */
public class ShopRevancedLogger extends Logger {

    Plugin plugin;

    // Custom log levels - Note: must be greater than INFO (800) to show up!
    public static final Level NOTICE = new Level("NOTICE", 700) {};
    public static final Level HELPFUL = new Level("HELPFUL", 600) {};
    public static final Level DEBUG = new Level("DEBUG", 500) {};
    public static final Level TRACE = new Level("TRACE", 400) {};
    public static final Level SPAM = new Level("SPAM", 300) {};
    public static final Level HYPER = new Level("HYPER", 100) {};

    // ANSI color codes for console output
    private static final String RESET  = "\u001B[0m";
    private static final String BOLD  = "\u001B[1m";
    private static final String RED    = "\u001B[31m";
    private static final String INTENSE_RED    = "\u001B[91m";
    private static final String YELLOW = "\u001B[33m";
    private static final String GREEN  = "\u001B[32m";
    private static final String BLUE   = "\u001B[34m";
    private static final String PURPLE = "\u001B[35m";
    private static final String CYAN   = "\u001B[36m";
    private static final String SOFT_PURPLE   = "\u001B[38;5;141m";
    private static final String CASH_GREEN   = "\u001B[38;5;40m";
    private static final String CASH_GREEN_BACKGROUND   = "\u001B[48;5;22m";
    private static final String INTENSE_YELLOW   = "\u001B[93m"; // Intense Yellow
    private static final String INTENSE_CYAN   = "\u001B[96m"; // Intense Yellow
    private static final String WHITE  = "\u001B[37m";
    private static final String INTENSE_WHITE  = "\u001B[97m";

    private static final String GREY  = "\u001B[38;5;250m";
    private static final String DIM_GREY  = "\u001B[38;5;242m";
    private static final String VERY_DIM_GREY  = "\u001B[38;5;237m";
    private static final String VERY_VERY_DIM_GREY  = "\u001B[38;5;235m";
    private static final String ALMOST_BLACK  = "\u001B[38;5;233m";

    private boolean enableColor = true;

    /**
     * Creates the plugin logger named after {@code context}'s plugin (color-wrapped when
     * colors are enabled), parented to the server's logger and initially set to
     * {@code Level.ALL} until a level is configured.
     *
     * @param context the owning plugin, providing the logger name and server logger parent
     * @param colorEnabled whether ANSI colors should be applied to logged messages
     */
    public ShopRevancedLogger(@NotNull Plugin context, boolean colorEnabled) {
        super(!colorEnabled ? context.getDescription().getName() : INTENSE_WHITE + context.getDescription().getName() + RESET, null);
        plugin = context;
        enableColor = colorEnabled;

        setParent(context.getServer().getLogger());
        setLevel(Level.ALL);
    }

    /**
     * Tests whether messages at the given level would pass the configured verbosity.
     *
     * @param level the level to test
     * @return {@code true} if {@code level} is at or above the configured log level
     */
    public boolean isLevelEnabled(Level level) {
        return this.getLogLevel().intValue() <= level.intValue();
    }

    /**
     * Reroutes a message to the colored convenience method for its level (SEVERE through
     * HYPER), dropping it when the configured verbosity is coarser; unrecognized custom
     * levels fall through to the JDK logger unchanged.
     *
     * @param level the level to log at
     * @param message the raw, uncolored message
     */
    @Override
    public void log(@NotNull Level level, @NotNull String message) {

        if (this.getLogLevel().intValue() > level.intValue()) { return; }
        // Add color formatting & reroute messages
        if (level == Level.SEVERE) { severe(message); }
        else if (level == Level.WARNING) { warning(message); }
        else if (level == Level.INFO) { info(message); }
        else if (level == NOTICE) { notice(message); }
        else if (level == HELPFUL) { helpful(message); }
        else if (level == DEBUG) { debug(message); }
        else if (level == TRACE) { trace(message); }
        else if (level == SPAM) { spam(message); }
        else if (level == HYPER) { hyper(message); }
        // Catch some custom unknown log level
        else super.log(level, message);
    }

    /**
     * Logs an already-colored message through the underlying JDK logger at
     * {@code Level.INFO} (keeping custom-level output visible to standard console
     * handlers), after dropping it when the configured verbosity is coarser than
     * {@code level}.
     *
     * @param level the ShopRevanced verbosity to filter against
     * @param message the pre-colored message
     */
    public void logFilterLevel(Level level, String message) {
        if (this.getLogLevel().intValue() > level.intValue()) { return; }
        super.log(Level.INFO, message);
    }

    /**
     * Wraps {@code message} in the given ANSI prefix and a reset suffix, translating
     * legacy {@code &} color codes; the message is returned untouched when coloring
     * is disabled.
     *
     * @param color ANSI escape sequence prefix to prepend
     * @param message the message to colorize
     * @return the colored message, or {@code message} unchanged when colors are disabled
     */
    public String addColor(String color, String message) {
        if (!enableColor) return message;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        return ChatColor.translateAlternateColorCodes('&',color + message + RESET);
    }

    // Normal Logging functions
    /** Logs {@code message} at SEVERE in bold intense red. @param message the message to log */
    public void severe(String message) { super.log(Level.SEVERE, addColor(BOLD + INTENSE_RED, message)); }
    /** Logs {@code message} at WARNING in bold intense yellow. @param message the message to log */
    public void warning(String message) { super.log(Level.WARNING, addColor(BOLD + INTENSE_YELLOW, message)); }
    /** Logs {@code message} at INFO in yellow. @param message the message to log */
    public void info(String message) { super.log(Level.INFO, addColor(YELLOW, message)); }
    // Additional Log Levels
    /** Logs a {@code [Notice]}-prefixed message in blue, dropped unless the configured verbosity is NOTICE or finer. @param message the message to log */
    public void notice(String message) { logFilterLevel(NOTICE, addColor(BLUE, "[Notice] " + message)); }
    /** Logs a {@code [Helpful]}-prefixed message in cyan for notable in-game events, dropped unless the configured verbosity is HELPFUL or finer. @param message the message to log */
    public void helpful(String message) { logFilterLevel(HELPFUL, addColor(CYAN, "[Helpful] " + message)); }
    /** Logs a {@code [Debug]}-prefixed message in dim grey, dropped unless the configured verbosity is DEBUG or finer. @param message the message to log */
    public void debug(String message) { logFilterLevel(DEBUG, addColor(DIM_GREY, "[Debug] " + message)); }
    /**
     * Sends a {@code [Debug]}-prefixed message directly to the Bukkit console sender,
     * bypassing the JDK logger entirely.
     *
     * @param message the message to send
     * @param withChatColors accepted for call-site compatibility; currently unused
     */
    public void debug(String message, boolean withChatColors) {
        if (this.getLogLevel().intValue() > DEBUG.intValue()) { return; }
        Bukkit.getConsoleSender().sendMessage(INTENSE_WHITE + "[" + plugin.getDescription().getName() + "] " + DIM_GREY + "[Debug] " + message + RESET);
    }
    /**
     * Logs {@code message} at DEBUG, followed by the throwable's rendered cause chain
     * and frames from {@link #getStackTrace(Throwable)}.
     *
     * @param message the message to log
     * @param t the throwable whose stack trace is appended
     */
    public void debug(String message, Throwable t) {
        debug(message);
        debug(getStackTrace(t), false);
    }
    /** Logs a {@code [Trace]}-prefixed message in very dim grey, dropped unless the configured verbosity is TRACE or finer. @param message the message to log */
    public void trace(String message) { logFilterLevel(TRACE, addColor(VERY_DIM_GREY, "[Trace] " + message)); }
    /** Logs a {@code [Spam]}-prefixed message in very dim grey, dropped unless the configured verbosity is SPAM or finer. @param message the message to log */
    public void spam(String message) { logFilterLevel(SPAM, addColor(VERY_VERY_DIM_GREY, "[Spam] " + message)); }
    /**
     * Sends a {@code [Spam]}-prefixed message directly to the Bukkit console sender,
     * bypassing the JDK logger entirely.
     *
     * @param message the message to send
     * @param withChatColors accepted for call-site compatibility; currently unused
     */
    public void spam(String message, boolean withChatColors) {
        if (this.getLogLevel().intValue() > SPAM.intValue()) { return; }
        Bukkit.getConsoleSender().sendMessage(INTENSE_WHITE + "[" + plugin.getDescription().getName() + "] " + DIM_GREY + "[Spam] " + message + RESET);
    }
    /** Logs a {@code [Hyper]}-prefixed message in near-black; still filtered at the SPAM level, so it only appears when SPAM or finer is enabled. @param message the message to log */
    public void hyper(String message) { logFilterLevel(SPAM, addColor(ALMOST_BLACK, "[Hyper] " + message)); }

    /**
     * Applies the configured verbosity by name ({@code info}/{@code normal}, notice,
     * helpful, debug, trace, spam, hyper), case-insensitively; {@code null} falls back
     * to INFO and unrecognized names leave the current level unchanged.
     *
     * @param level level name from {@code config.yml}'s {@code logLevel} key
     */
    public void setLogLevel(String level) {
        if (level == null) { setLevel(Level.INFO); return; }
        if (level.equalsIgnoreCase("info") || level.equalsIgnoreCase("normal")) { setLevel(Level.INFO); }
        else if (level.equalsIgnoreCase("notice")) { setLevel(NOTICE); }
        else if (level.equalsIgnoreCase("helpful")) { setLevel(HELPFUL); }
        else if (level.equalsIgnoreCase("debug")) { setLevel(DEBUG); }
        else if (level.equalsIgnoreCase("trace")) { setLevel(TRACE); }
        else if (level.equalsIgnoreCase("spam")) { setLevel(SPAM); }
        else if (level.equalsIgnoreCase("hyper")) { setLevel(HYPER); }
    }

    /**
     * Returns the currently configured verbosity level.
     *
     * @return the active {@link Level} of this logger
     */
    public Level getLogLevel() {
        /** Resolved by direct delegation to the inherited {@code getLevel()}. */
        return getLevel();
    }

    /**
     * Toggles ANSI coloring for subsequently logged messages.
     *
     * @param enabled {@code true} to colorize console output
     */
    public void enableColor(boolean enabled) {
        enableColor = enabled;
    }

    /**
     * Renders {@code t} as a multi-line trace: each throwable in the cause chain followed
     * by its frames, with causes after the first prefixed by {@code Caused by:}. The walk
     * stops at a {@code null} cause or a repeat (identity-based cycle guard), so cyclic
     * cause chains terminate; suppressed exceptions are not included.
     *
     * @param t the throwable to render
     * @return the rendered trace, empty if {@code t} is {@code null}
     */
    // Get the stack trace of a Throwable as a string
    public String getStackTrace(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = t; current != null && seen.add(current); current = current.getCause()) {
            if (current != t) {
                sb.append("Caused by: ");
            }
            sb.append(current).append(System.lineSeparator());
            for (StackTraceElement element : current.getStackTrace()) {
                sb.append("\tat ").append(element).append(System.lineSeparator());
            }
        }
        return sb.toString();
    }
}



