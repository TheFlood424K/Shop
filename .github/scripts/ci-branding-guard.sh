#!/usr/bin/env bash
#
# ci-branding-guard.sh
#
# Fails if old Shop v2.0 branding reappears in tracked files outside the
# allowlist. Intended for Linux CI (GitHub Actions). A PowerShell twin for
# local Windows runs lives at .github/scripts/ci-branding-guard.ps1.
#
# Guarded patterns (old branding that must not spread):
#   1. "shop v2"           (case-insensitive)  — legacy product line name
#   2. "v2.0"              (literal)          — legacy version line
#   3. "Shop-<digit>"      (literal)          — legacy JAR name, e.g. Shop-2.0.0.jar
#
# Allowlist (file -> reason). Files here are permitted to retain legacy branding
# because they document the migration, credits, upstream attribution, or project
# identity. Any other tracked file containing a guarded pattern fails CI.
#
# Allowlist reasons:
#   - real git tags (v2.0* if they exist)
#   - credits to original Shop by SnowGears
#   - SpigotMC #9628 link
#   - upstream snowgears/Shop issue link
#   - bStats plugin ID 35542
#   - Discord link
#   - repo name TheFlood424K/Shop
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

# pattern label -> grep expression
declare -A PATTERNS=(
  ["shop v2"]='shop v2'
  ["v2.0"]='v2\.0'
  ["Shop-<digit> JAR"]='Shop-[0-9]'
)

# allowlist: file path -> reason
declare -A ALLOWLIST=(
  ["README.md"]="Credits to original Shop by SnowGears; SpigotMC #9628 link; upstream snowgears/Shop issue link; bStats plugin ID 35542; Discord link; repo name TheFlood424K/Shop; v2.0 migration docs"
  ["wiki/home.md"]="v2.0 modernization docs; SnowGears credits; SpigotMC #9628 link; Discord link; repo name TheFlood424K/Shop"
  ["wiki/worldguard.md"]="v2.0 integration documentation"
  ["wiki/trust-players.md"]="v2.0 feature documentation"
  ["wiki/player-instructions.md"]="v2.0 feature documentation"
  ["wiki/permissions.md"]="v2.0 permissions documentation"
  ["wiki/metrics.md"]="v2.0 metrics; bStats plugin ID 35542"
  ["wiki/languageConfigs.md"]="v2.0 text-formatting documentation"
  ["wiki/config.md"]="v2.0 config documentation; repo name TheFlood424K/Shop"
  ["wiki/ast-grep.md"]="v2.0 static-analysis documentation"
  ["MIGRATION_PLAN.md"]="v2.0 modernization migration plan"
  ["CONTRIBUTING.md"]="v2.0 contribution guide; repo name TheFlood424K/Shop; upstream snowgears/Shop issue link"
  [".wuniq/config.yaml"]="v2.0 migration line; repo name TheFlood424K/Shop"
  ["Shop.wuniq"]="v2.0 migration line; project name ShopRevanced; repo name TheFlood424K/Shop"
  [".github/agents/shop-implementer.agent.md"]="Shop v2.0 agent role description"
  [".github/agents/shop-qa.agent.md"]="Shop v2.0 agent role description"
  [".github/agents/shop-reviewer.agent.md"]="Shop v2.0 agent role description"
  [".cursor/rules/shop-codequality.mdc"]="Shop v2.0 code-quality guidelines"
  [".github/skills/shop-plugin-development/SKILL.md"]="Shop v2.0 skill description for the modernized codebase"
  ["PROJECT_BRIEF.md"]="v2.0 project brief documenting the modernization release line"
)

is_allowlisted() {
  local file="$1"
  [[ -n "${ALLOWLIST[$file]+x}" ]]
}

failures=0

# Tracked files only (excludes untracked build output and .git).
while IFS= read -r file; do
  # Skip allowlisted files entirely.
  if is_allowlisted "$file"; then
    continue
  fi

  if [[ ! -f "$file" ]]; then
    continue
  fi

  for label in "${!PATTERNS[@]}"; do
    pattern="${PATTERNS[$label]}"
    if [[ "$label" == "shop v2" ]]; then
      matches="$(grep -in -- "$pattern" "$file" 2>/dev/null || true)"
    else
      matches="$(grep -n -- "$pattern" "$file" 2>/dev/null || true)"
    fi
    if [[ -n "$matches" ]]; then
      echo "BRANDING VIOLATION: '$label' found in $file (not in allowlist):"
      while IFS= read -r line; do
        echo "  $line"
      done <<< "$matches"
      failures=$((failures + 1))
    fi
  done
done < <(git ls-files)

if [[ $failures -gt 0 ]]; then
  echo
  echo "CI branding guard failed: $failures file(s) contain old Shop v2.0 branding outside the allowlist."
  echo "Either remove the branding or add the file to the ALLOWLIST in $0 with a reason."
  exit 1
fi

echo "CI branding guard passed: no old Shop v2.0 branding outside the allowlist."
exit 0
