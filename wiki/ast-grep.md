# ast-grep — Static Analysis for Shop v2.0

Shop uses [ast-grep](https://ast-grep.github.io/) for static analysis of Java source code. Rules enforce the project's hard constraints and catch common quality issues before they reach CI.

## Rules

All rules live under `.github/ast-grep/rules/` and are loaded from `.github/ast-grep/config.yaml`.

| Rule | Severity | Purpose |
| --- | --- | --- |
| `no-spigotmc-imports` | ERROR | Blocks `import org.spigotmc.*` (any subpackage, including static imports) — legacy Spigot API must not be reintroduced |
| `no-bungee-chat-imports` | ERROR | Blocks `import net.md_5.bungee.*` — BungeeCord chat components and legacy `ChatColor` are prohibited |
| `no-player-spigot-sendmessage` | ERROR | Blocks `receiver.spigot().sendMessage(...)` — use Adventure `Component` instead |
| `quality-no-system-out-println` | WARNING | Flags `System.out`/`System.err` print/println/printf calls — use `ShopRevancedLogger` |
| `quality-no-debug-code` | WARNING | Flags `printStackTrace()` — log exceptions through the logger instead |
| `security-no-hardcoded-secrets` | ERROR | Flags variables named like secrets/passwords/tokens with string literals |

## Running Locally

The upstream `install.sh` no longer exists. Download the release binary directly (v0.51.3 or later):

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

Scan the codebase:

```powershell
# From the repository root
ast-grep scan --config .github/ast-grep/config.yaml --min-severity warning --report-style short core/src
```

Run a single rule:

```powershell
ast-grep scan --config .github/ast-grep/config.yaml --rule .github/ast-grep/rules/no-spigotmc-imports.yaml core/src
```

### Interpreting results

- **ERROR** rules must have zero matches — any match is a hard constraint violation and fails CI.
- **WARNING** rules should have zero matches in production code. Intentional debug logging (e.g., `TX_DEBUG_LOGGING`-guarded `System.out.println` in `PriceNegotiator.java` and `Transaction.java`) is the only accepted exception and should be reviewed case by case.
- Test files under `core/src/test/` are scanned as well; matches there should be fixed or the rule adjusted.
- `ast-grep scan` exits non-zero only when error-severity findings exist; warnings are reported without failing the build.

## Rule tests

Every rule has regression tests under `.github/ast-grep/rule-tests/` with `valid` and `invalid` snippets, plus snapshot baselines in `rule-tests/__snapshots__/`. Run them with:

```powershell
ast-grep test --config .github/ast-grep/config.yaml
```

CI runs this before scanning, so a malformed rule fails loudly instead of silently matching nothing.

## CI

ast-grep runs inside the unified [CI workflow](.github/workflows/build.yml), which triggers on every push and pull request to `main`, `master`, and `develop`. The same run validates rules with `ast-grep test`, scans `core/src`, builds and tests the plugin, reports JaCoCo coverage, checks Javadoc coverage with `scripts/docstring-coverage.py`, renders the color-coded dependency graph with `scripts/dep-graph-report.py`, and submits the Maven dependency graph — producing a single `ci` check.

On pull requests all of these results are posted together as one auto-updating comment: the workflow finds an existing comment starting with `<!-- shop-ci-report -->` and patches it in place (or creates one), so rapid pushes never flood the conversation. GitHub has no API to pin a comment on a pull request, so the comment is additionally surfaced at the top of the conversation through a `> [!IMPORTANT]` banner at the very top of the PR description (managed via `<!-- shop-ci-banner:start -->` / `<!-- shop-ci-banner:end -->` markers; the rest of the description is preserved).

The report is organized for quick scanning:

- **Overall status** — a single PASS/FAIL headline naming exactly what failed.
- **At a glance** — one table with a status icon, the measured result, and the next action for every check.
- **Do next** — a checkbox action list (failures first, then cleanup items) with concrete steps.
- **Findings by rule** — each ast-grep rule gets a "How to fix" resolution plus its locations; errors are expanded, warnings collapsed.
- **Docstring coverage** — the measured percentage against the `DOCSTRING_MIN` gate (default 60%); below the gate fails CI, and the undocumented symbols are listed for direct fixing.
- **Dependency graph** — a Mermaid graph color-coding every module (blue), up-to-date dependency (green), outdated dependency (amber), snapshot dependency (red), and unresolvable version (gray), followed by an outdated-deps table (current vs latest from Maven Central) and the snapshot list.

Error-severity ast-grep findings fail the check; warnings are advisory and never fail the build.

## Adding or modifying rules

1. Create or edit a `.yaml` file under `.github/ast-grep/rules/`.
2. Top-level keys are `id`, `language`, `severity`, `message`, and `rule`; severity values must be lowercase (`off`, `hint`, `info`, `warning`, `error`).
3. Known gotchas in the current rule set (verified against ast-grep 0.51.3):
   - Pattern blocks for method invocations must omit the trailing `;`, otherwise the pattern root parses as `expression_statement` and `kind: method_invocation` never intersects.
   - Import rules use a `regex` on the `import_declaration` node because pattern metavariables cannot span `scoped_identifier` subpackages.
   - Composite conditions (`all`/`any`) combining `kind` with `has` must sit at the top level; a nested `has: {all: [...]}` struct does not match.
4. Add test cases under `.github/ast-grep/rule-tests/<rule-id>.yml` with both `valid` and `invalid` snippets, then run `ast-grep test` locally. Use `ast-grep test --update-all` to regenerate snapshots after changing a rule's output.
5. Test locally with `ast-grep scan` before committing.
6. Rule IDs must be unique across all rule files.
