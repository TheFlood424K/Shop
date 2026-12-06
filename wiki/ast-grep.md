# ast-grep — Static Analysis for ShopRevanced 1.12.0

ShopRevanced uses [ast-grep](https://ast-grep.github.io/) for static analysis of Java source code. Rules enforce the project's hard constraints and catch common quality issues before they reach CI.

## Scan scope

ast-grep scans Java sources under:

- `core/src` — plugin implementation and tests
- `debug/src` — debug companion module sources and tests
- `core/src/it/java` — integration-test sources, **only when the directory exists** (present in this repository)

All directories are relative to the repository root. The local scan command below lists each existing directory explicitly.

## Rules

All rules live under `.github/ast-grep/rules/` and are loaded from `.github/ast-grep/config.yaml`.

| Rule | Severity | Purpose |
| --- | --- | --- |
| `no-spigotmc-imports` | ERROR | Blocks `import org.spigotmc.*` (any subpackage, including static imports) — legacy Spigot API must not be reintroduced |
| `no-bungee-chat-imports` | ERROR | Blocks `import net.md_5.bungee.*` — BungeeCord chat components and legacy `ChatColor` are prohibited |
| `no-player-spigot-sendmessage` | ERROR | Blocks `receiver.spigot().sendMessage(...)` — use Adventure `Component` instead |
| `security-no-hardcoded-secrets` | ERROR | Flags variables named like secrets/passwords/tokens assigned string literals |
| `test-no-thread-sleep` | ERROR | Flags `Thread.sleep(...)` in test sources — blocking sleeps make tests flaky and slow |
| `test-no-junit4` | ERROR | Flags JUnit 4 imports (`org.junit.*`) in test sources — the project standardized on JUnit 5 |
| `quality-no-system-out-println` | WARNING | Flags `System.out`/`System.err` print/println/printf calls — use `ShopRevancedLogger` |
| `quality-no-debug-code` | WARNING | Flags `printStackTrace()` — log exceptions through the logger instead |

### Rule details and example violations

**no-spigotmc-imports** (ERROR)

```java
import org.spigotmc.SomeClass;       // violation
import static org.spigotmc.X.y;      // violation
```

Uses a `regex` on the `import_declaration` node so it matches any package depth, including static imports.

**no-bungee-chat-imports** (ERROR)

```java
import net.md_5.bungee.api.chat.TextComponent;   // violation
import net.md_5.bungee.api.ChatColor;            // violation
import static net.md_5.bungee.api.ChatColor.of;  // violation
```

**no-player-spigot-sendmessage** (ERROR)

```java
player.spigot().sendMessage(Component.text("hi"));   // violation
```

Use `player.sendMessage(component)` instead. The pattern matches `method_invocation` and must omit the trailing `;`.

**security-no-hardcoded-secrets** (ERROR)

```java
String password = "hunter2";      // violation
private String apiKey = "abc123"; // violation
String AUTH_TOKEN = "xyz-123";    // violation
```

Flags `variable_declarator` nodes whose identifier matches `(?i)(secret|password|passwd|pwd|token|api[_-]?key|private[_-]?key)\b` and that carry a `string_literal`. The trailing word boundary means `tokenCount` and `passwordHash` are not flagged. Covers local variables, fields, and parameters.

**test-no-thread-sleep** (ERROR)

```java
void testSomething() throws Exception {
    Thread.sleep(1000);   // violation — blocks a test thread
}
```

Applies to test sources. Prefer polling or assertion-based waiting instead of sleeping.

**test-no-junit4** (ERROR)

```java
import org.junit.Test;      // violation
import org.junit.Assert;    // violation
```

JUnit 5 (`org.junit.jupiter.api.*`) is the project standard and is not flagged.

**quality-no-system-out-println** (WARNING)

```java
System.out.println("debug");    // violation
System.err.printf("x=%s", x);   // violation
```

Use `ShopRevancedLogger` or the plugin logger instead. Pattern blocks omit the trailing `;`.

**quality-no-debug-code** (WARNING)

```java
catch (Exception e) {
    e.printStackTrace();   // violation
}
```

Log exceptions through the logger instead.

## Running locally

Install the ast-grep CLI. The upstream `install.sh` no longer exists (404); download the release binary directly (v0.51.3 or later, matching the `AST_GREP_VERSION` pin in CI):

```powershell
# Windows (PowerShell)
$version = "0.51.3"
curl.exe -sSL --fail -o "$env:TEMP\ast-grep.zip" "https://github.com/ast-grep/ast-grep/releases/download/$version/app-x86_64-pc-windows-msvc.zip"
Expand-Archive -Force "$env:TEMP\ast-grep.zip" -DestinationPath "$env:TEMP\ast-grep"
& "$env:TEMP\ast-grep\ast-grep.exe" --version
```

```bash
# Linux / macOS (GitHub CI uses the x86_64-unknown-linux-gnu build)
curl -sSL --fail -o /tmp/ast-grep.zip "https://github.com/ast-grep/ast-grep/releases/download/0.51.3/app-x86_64-unknown-linux-gnu.zip"
unzip -o /tmp/ast-grep.zip -d ~/.local/bin
ast-grep --version
```

Scan the codebase from the repository root:

```powershell
# Scan all in-scope source trees (omit core/src/it/java if it does not exist)
sg scan --config .github/ast-grep/config.yaml --min-severity warning core/src debug/src core/src/it/java
```

Run a single rule:

```powershell
ast-grep scan --config .github/ast-grep/config.yaml --rule .github/ast-grep/rules/no-spigotmc-imports.yaml core/src
```

### Interpreting results

- **ERROR** rules must have zero matches — any match is a hard constraint violation and fails CI.
- **WARNING** rules should have zero matches in new or changed code; existing warnings are tracked as a known budget (see Known limitations) and are advisory only — they never fail the build.
- Test files under `core/src/test/`, `core/src/it/java/`, and `debug/src/test/` are scanned as well; the `test-no-*` rules target test sources specifically.
- `ast-grep scan` exits non-zero only when error-severity findings exist; warnings are reported without failing the build.

## CI behavior

ast-grep runs inside the unified [CI workflow](.github/workflows/build.yml), which triggers on every push and pull request to `main`, `master`, and `develop`. The same run validates rules with `ast-grep test`, scans the in-scope source trees, builds and tests the plugin, reports JaCoCo coverage, checks Javadoc coverage with `scripts/docstring-coverage.py`, renders the color-coded dependency graph with `scripts/dep-graph-report.py`, and submits the Maven dependency graph — producing a single `ci` check.

On pull requests all of these results are posted together as one auto-updating comment: the workflow finds an existing comment starting with `<!-- shop-ci-report -->` and patches it in place (or creates one), so rapid pushes never flood the conversation. GitHub has no API to pin a comment on a pull request, so the comment is additionally surfaced at the top of the conversation through a `> [!IMPORTANT]` banner at the very top of the PR description (managed via `<!-- shop-ci-banner:start -->` / `<!-- shop-ci-banner:end -->` markers; the rest of the description is preserved).

The report is organized for quick scanning:

- **Overall status** — a single PASS/FAIL headline naming exactly what failed.
- **At a glance** — one table with a status icon, the measured result, and the next action for every check.
- **Do next** — a checkbox action list (failures first, then cleanup items) with concrete steps.
- **Findings by rule** — each ast-grep rule gets a "How to fix" resolution plus its locations; errors are expanded, warnings collapsed.
- **Docstring coverage** — the measured percentage against the `DOCSTRING_MIN` gate (default 60%); below the gate fails CI, and the undocumented symbols are listed for direct fixing.
- **Dependency graph** — a Mermaid graph color-coding every module (blue), up-to-date dependency (green), outdated dependency (amber), snapshot dependency (red), and unresolvable version (gray), followed by an outdated-deps table (current vs latest from Maven Central) and the snapshot list.

Error-severity ast-grep findings fail the check; warnings are advisory and never fail the build. Rule validation (`ast-grep test`) runs before the scan, so a malformed rule fails CI loudly instead of silently matching nothing.

## Known limitations

- **43 `quality-no-debug-code` warnings are a known budget, not a mass-refactoring target.** The baseline run reports 43 `printStackTrace()` findings across 20 production files. They are reported as warnings and never fail the build; individual fixes are welcome but must not be bundled into unrelated PRs.
- **`security-no-hardcoded-secrets` covers `variable_declarator` nodes only** — local variables, fields, and parameters with identifier hints and string-literal initializers. Secrets constructed at runtime or read from environment variables are not flagged.
- **Import rules flag imports, not fully-qualified usage.** `org.spigotmc.X` referenced by fully-qualified name without an import declaration is not matched.
- **`test-no-thread-sleep` and `test-no-junit4` apply to test sources.** Because ast-grep scans whole directories, the rules flag `Thread.sleep()` calls and `org.junit.*` imports wherever they occur in scanned test trees; keep that in mind when adding test helpers.

## Rule tests

Every rule has regression tests under `.github/ast-grep/rule-tests/` with `valid` and `invalid` snippets, plus snapshot baselines in `rule-tests/__snapshots__/`. Run them with:

```powershell
ast-grep test --config .github/ast-grep/config.yaml
```

CI runs this before scanning, so a malformed rule fails loudly instead of silently matching nothing. Use `ast-grep test --update-all` to regenerate snapshots after changing a rule's output.

## Adding or modifying rules

1. Create or edit a `.yaml` file under `.github/ast-grep/rules/`.
2. Top-level keys are `id`, `language`, `severity`, `message`, and `rule`; severity values must be lowercase (`off`, `hint`, `info`, `warning`, `error`).
3. Known gotchas in the current rule set (verified against ast-grep 0.51.3):
   - Pattern blocks for method invocations must omit the trailing `;`, otherwise the pattern root parses as `expression_statement` and `kind: method_invocation` never intersects.
   - Import rules use a `regex` on the `import_declaration` node because pattern metavariables cannot span `scoped_identifier` subpackages.
   - Composite conditions (`all`/`any`) combining `kind` with `has` must sit at the top level; a nested `has: {all: [...]}` struct does not match.
4. Add test cases under `.github/ast-grep/rule-tests/<rule-id>.yml` with both `valid` and `invalid` snippets, then run `ast-grep test` locally. Snapshot baselines live in `.github/ast-grep/rule-tests/__snapshots__/<rule-id>-snapshot.yml`.
5. Test locally with `ast-grep scan` before committing.
6. Rule IDs must be unique across all rule files.
