![GitHub Release](https://img.shields.io/github/v/release/TheFlood424K/Shop) [![CI](https://github.com/TheFlood424K/Shop/actions/workflows/build.yml/badge.svg)](https://github.com/TheFlood424K/Shop/actions/workflows/build.yml) ![Java 25](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white) ![Paper 26.3](https://img.shields.io/badge/Paper-26.3-16A085?logo=papermc&logoColor=white) ![Folia](https://img.shields.io/badge/Folia-supported-4CAF50) ![DivineMC](https://img.shields.io/badge/DivineMC-compatible-7E57C2) ![GeyserMC/Floodgate](https://img.shields.io/badge/GeyserMC%2FFloodgate-compatible-00A8E8) ![bStats Servers](https://img.shields.io/bstats/servers/35542) ![bStats Players](https://img.shields.io/bstats/players/35542)

[![520ef725efdc8caad836d0370a17d58ce8ee99b2](https://github.com/user-attachments/assets/075aaff3-2328-4672-89af-32bc86ec3fcd)](https://www.spigotmc.org/resources/shop-the-intuitive-shop-plugin.9628/)

## ShopRevanced

**ShopRevanced is a chest-based shop plugin for Minecraft Java Edition 26.2. Compatible with PaperMC, DivineMC, Folia, and GeyserMC/Floodgate.**

ShopRevanced lets players create in-game buy, sell, barter, combo, and gamble shops without learning a complex command system. Shops can be made from a container and sign or through a guided chat flow, while server owners retain detailed control over permissions, economy, protection integrations, displays, logging, and localization.

Version **1.12.0** is a complete modernization of the original plugin: PaperMC 26.2 APIs, Java 25, Folia-safe scheduling, Adventure Components, and refreshed integration dependencies.

[![Server Metrics](https://bstats.org/signatures/bukkit/shop-the-intuitive-shop-plugin.svg)](https://bstats.org/plugin/bukkit/shop-the-intuitive-shop-plugin/35542)

## Features

- **Five shop types:** Buy, sell, barter, combo, and gamble shops
- **Flexible currencies:** Physical items, VaultUnlocked-backed virtual currency, or experience points
- **Two creation flows:** Create from a sign or use the guided chest-punch/chat flow
- **Player and admin shops:** Restrict creation by type, world, cost, and build limit
- **Rich item matching:** Handles renamed items, descriptions, enchantments, durability, repair cost, and custom player heads
- **Modern text pipeline:** Kyori Adventure Components with MiniMessage and legacy-code compatibility
- **Flexible displays:** Floating item, glass case, large item, item frame, or no display
- **Optional holographic information:** Configurable shop details above container blocks
- **Shop discovery:** Search, browse, and optionally teleport to shops through the GUI
- **Protection-aware operation:** Integrates with WorldGuard, Towny, GriefPrevention3D, LWC, PlotSquared, BentoBox, AdvancedRegionMarket, Bolt, BlockProt, and CashierLock
- **Map integrations:** DynMap and BlueMap markers
- **Transaction logging:** Embedded H2, MySQL, or MariaDB logging with offline purchase notifications
- **Bedrock compatibility:** GeyserMC and Floodgate players are detected and supported
- **Modern server support:** PaperMC 26.2+ (base distribution), DivineMC 26.2–26.3, and Folia through separate compatibility distributions
- **Platform compatibility modules:** `shop-compat-api` is shared by the Paper base, while `shop-compat-folia` and `shop-compat-divinemc` are packaged only by their respective distributions
- **No NMS modules:** Version-specific server internals and `org.spigotmc.*` imports were removed in 1.12.0
- **Spawner shops:** Sell crate keys through spawner-based shop entries (configurable via `spawnerShops`)

## Shop Types

- **Sell shops:** Sell items to other players
- **Buy shops:** Buy items from other players
- **Barter shops:** Exchange one item for another
- **Combo shops:** Buy and sell the same item from one shop
- **Gamble shops:** Let players risk currency for a configured random item

## Economy Commands

ShopRevanced includes a comprehensive economy system with the following commands:

### `/daily` — Daily Rewards
Claim your daily reward with streak tracking and cooldown.
- `/daily` — Claim your daily reward
- `/daily streak` — View your current streak
- `/daily info` — Check when your next reward is available
- **Permission:** `eco.daily` (default: true)

### `/leaderboard` — Economy Leaderboards
View top players across 6 leaderboard types.
- `/leaderboard <type> [page]` — View leaderboard (GUI or text)
- **Types:** `balance`, `earners`, `spenders`, `sellers`, `buyers`, `traders`
- **Aliases:** `/lb`
- **Permission:** `eco.leaderboard` (default: true)

### `/balance` — Balance & Sidebar
Check your balance or toggle the sidebar display.
- `/balance` — View your balance
- `/balance <player>` — View another player's balance (requires `eco.balance.other`)
- `/balance sidebar on|off` — Toggle sidebar display
- **Aliases:** `/bal`, `/money`, `/eco`
- **Permission:** `eco.balance` (default: true)

### `/shop transactions` — Transaction History
View your personal transaction history with filters.
- `/shop transactions [page] [all|income|expense]` — Open transaction history GUI
- **Aliases:** `/shop txhistory`
- **Permission:** `eco.transactions` (default: true)

### `/shop tx lookup` — Admin Transaction Lookup
Look up any transaction by ID or player (admin only).
- `/shop tx lookup <transaction_id|player> [page]` — Look up transaction details
- **Permission:** `eco.tx.lookup` (default: op)

## PlaceholderAPI Placeholders

When PlaceholderAPI is installed, ShopRevanced provides the following economy placeholders:

| Placeholder | Description |
|-------------|-------------|
| `%economy_balance%` | Player's raw balance |
| `%economy_balance_fmt%` | Player's formatted balance (with currency symbol) |
| `%economy_daily_streak%` | Player's current daily reward streak |
| `%economy_daily_cooldown%` | Minutes until next daily claim (0 if available) |
| `%economy_daily_sell_limit%` | Daily sell limit (if configured) |
| `%economy_leaderboard_<type>_<rank>%` | Leaderboard entry (e.g., `%economy_leaderboard_balance_1%`) |

**Leaderboard types:** `balance`, `earners`, `spenders`, `sellers`, `buyers`, `traders`
**Ranks:** 1-10

## Usage

### Sign creation

1. Place a sign on a chest, barrel, or other enabled container.
2. Enter the shop details:

   ```text
   [Shop]
   amount of item
   price of item
   buy/sell/barter
   ```

3. Hold the item you want to trade and punch the sign.
4. Right-click the sign using the configured action mapping to buy or sell.

### Guided creation

1. Shift-punch a supported container while holding the desired item.
2. Enter the shop type, item amount, and price in chat.
3. Shop creates the sign and finishes the setup automatically.

Both methods are configurable. See the [player instructions](wiki/player-instructions.md) and [configuration reference](wiki/config.md) for details.

## Requirements

### Server

- PaperMC **26.2 or newer**
- DivineMC **26.2–26.3**
- Folia distribution (declares `folia-supported: true` and uses region-aware scheduling)
- Java **25** on the server runtime

Optional integrations are detected at runtime and are not required to run ShopRevanced.

### Metrics (bStats)

ShopRevanced reports anonymous usage statistics to [bStats.org](https://bstats.org) so maintainers can understand how the plugin is used across servers. No player names, IP addresses, or server identifiers are transmitted. See the [bStats metrics documentation](wiki/metrics.md) for what is collected and how to opt out.

### Build

- JDK **25**
- Maven **3.9+**, or the included Maven wrapper

## Installation

1. Back up your existing ShopRevanced data and configuration.
2. Download the ShopRevanced JAR from [GitHub Releases](https://github.com/TheFlood424K/Shop/releases).
3. Stop the server and replace the old ShopRevanced JAR in `plugins/`.
4. Start PaperMC, DivineMC, or Folia and review the generated configuration.
5. Install VaultUnlocked plus an economy provider if `currency.type` is `VAULT`.

> **Upgrading:** 1.12.0 is a breaking overhaul. Review the [migration plan](MIGRATION_PLAN.md) and back up shop data before upgrading from an earlier release line.

## Required ShopRevanced Migration

**ShopRevanced is a breaking update that requires migration. Do not replace the old JAR and start a production server without a backup and migration check.** Shop definitions, configuration, messages, item currency, and the optional transaction database can have different migration requirements; the automatic H2 step below does not replace a full backup or post-upgrade verification.

1. Stop the server and copy the entire `plugins/Shop/` directory and the previous Shop JAR to a location outside the plugin directory. Back up any external MySQL/MariaDB logging database separately.
2. Confirm the server meets the Java and supported-server baseline, then replace the old JAR. Never run the legacy and ShopRevanced JARs together.
3. Review configuration changes before startup. Virtual currency uses `currency.type: VAULT` and requires both VaultUnlocked and a compatible economy provider.
4. Start once on a production-like copy when possible. Review all migration messages and errors, confirm the expected shops load, and test buying, selling, stock, displays, and offline purchase notifications.
5. Keep the backup until the migrated server has been verified. Do not delete timestamped H2 backups or migration-journal files while troubleshooting.

### Legacy H2 Transaction Database

For `logging.type: FILE`, Shop stores its transaction database at `plugins/Shop/data/<logging.databaseName>.mv.db`. On startup, a supported legacy H2 database is exported with an isolated legacy driver and imported into the current H2 format. The original file is preserved beside the database as:

```text
<databaseName>.mv.db.pre-h2-migration-yyyyMMdd-HHmmss
```

The migrator snapshots the original before opening it, verifies the imported database, and retries safely after an interrupted migration. A failed migration disables only database logging and offline purchase notifications; normal shops remain available. Shop logs the error and does not claim to repair a generally corrupt database.

If migration fails, stop the server. Keep the original `.mv.db`, any `.pre-h2-migration-*` backup, and any `.h2-migration-in-progress` journal. Restore your full backup, or copy the timestamped backup back to the exact original `.mv.db` filename while the server is stopped. Remove a migration journal only after the original file has been restored and verified; otherwise Shop can use it to recover on the next startup. See the [migration plan](MIGRATION_PLAN.md) and [database configuration guide](wiki/config.md#legacy-h2-migration-and-recovery) for details.

## Building from Source

From PowerShell at the repository root:

```powershell
.\mvnw.cmd clean package
```

Or use a local Maven installation:

```powershell
mvn clean package
```

The distributable JAR is written to `target/ShopRevanced-{version}.jar`. An optional developer distribution that enables the `debug` configuration section is written to `target/debug/ShopRevanced-Debug-{version}.jar`; release builds publish it alongside the regular JAR on [GitHub Releases](https://github.com/TheFlood424K/Shop/releases). The ShopRevanced-Debug JAR runs on the same platforms as the regular distributions — PaperMC 26.2+, Folia, and DivineMC 26.2–26.3.

See [CONTRIBUTING.md](CONTRIBUTING.md) for test and coverage commands.

## Developer Resources

- [Paper API documentation](https://docs.papermc.io/paper/dev/)
- [Folia documentation](https://docs.papermc.io/folia/reference/)
- [DivineMC](https://divinemc.org/)
- [Adventure documentation](https://docs.advntr.dev/)
- [GeyserMC](https://geysermc.org/) and [Floodgate](https://geysermc.org/wiki/floodgate)
- [Project brief](PROJECT_BRIEF.md) and [migration plan](MIGRATION_PLAN.md)
- Wiki guides in [`wiki/`](wiki/) — including [bStats metrics](wiki/metrics.md)

## Contributing

Issues, fixes, documentation improvements, and integrations are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for the Java 25 and Maven workflow, test commands, coding expectations, and pull-request checklist.

## Versioning

ShopRevanced follows [semantic versioning](https://semver.org/) with release tags in the form `vMAJOR.MINOR.PATCH`.

- **MAJOR:** Breaking changes or a complete overhaul
- **MINOR:** Backwards-compatible features or significant enhancements
- **PATCH:** Backwards-compatible bug fixes

**1.12.0** marks the breaking PaperMC/Folia modernization overhaul. Later releases retain the 1.12.0 configuration and API baseline unless the major version changes again.

Maintainers publish each release through the **Release** GitHub Actions workflow. It creates the annotated version tag, attaches the matching distribution JAR, and publishes a generated changelog with the release notes.

## Support

- Report ShopRevanced bugs and feature requests in [TheFlood424K/Shop issues](https://github.com/TheFlood424K/Shop/issues).
- Use the [upstream Shop issue tracker](https://github.com/snowgears/Shop/issues) for issues that affect the original plugin as well.
- Join the [Shop Discord](https://discord.gg/GpSwEWS) for support and discussions.
- Include your server software, Java version, Shop version, relevant configuration, and a complete error log when reporting a problem.

## Credits and Acknowledgements

Shop began as the original **Shop** plugin by **SnowGears / Tanner Embry** ([SpigotMC resource #9628](https://www.spigotmc.org/resources/shop-the-intuitive-shop-plugin.9628/)). The 1.12.0 modernization preserves that foundation and the work of earlier contributors.

Original authors and contributors acknowledged in the 1.12.0 modernization:

- **SnowGears / Tanner Embry** — original plugin author and upstream foundation
- **TonyJamesStark**
- **Caleb Graham**
- **Alex Floyd**
- **Kingidk**
- **Sky Young / OstlerDev**
- **SXRWahrheit**
- **TheFlood424K** — fork maintainer and principal modernization contributor
- **Roman-Emperor-42** — concurrent collection patterns used in the thread-safety fixes

The 1.12.0 fork contributors and automation retain authorship of the new modernization, dependency, CI, documentation, and test work.
