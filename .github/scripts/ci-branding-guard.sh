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

# allowlist: file path -> reason. Kept minimal: the docs were rebranded, so
# only the historical wuniq records still legitimately contain legacy strings.
declare -A ALLOWLIST=(
  [".wuniq/config.yaml"]="historical wuniq migration line record (line: v2.0), kept verbatim"
  ["Shop.wuniq"]="historical wuniq migration line record (line: v2.0), kept verbatim"
)

# The guard scripts contain the guarded strings in their own pattern
# definitions and messages; exclude them from the scan.
SELF_SCRIPTS=(
  ".github/scripts/ci-branding-guard.sh"
  ".github/scripts/ci-branding-guard.ps1"
)

is_allowlisted() {
  local file="$1"
  [[ -n "${ALLOWLIST[$file]+x}" ]]
}

failures=0

is_self_script() {
  local file="$1"
  local s
  for s in "${SELF_SCRIPTS[@]}"; do
    [[ "$file" == "$s" ]] && return 0
  done
  return 1
}

# Tracked files only (excludes untracked build output and .git).
while IFS= read -r file; do
  # Skip allowlisted files entirely.
  if is_allowlisted "$file"; then
    continue
  fi

  # Skip the guard scripts themselves (they define the guarded patterns).
  if is_self_script "$file"; then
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
