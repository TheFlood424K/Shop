# ci-branding-guard.ps1
#
# Fails if old Shop v2.0 branding reappears in tracked files outside the
# allowlist. Twin of .github/scripts/ci-branding-guard.sh for local Windows
# (PowerShell) runs. Linux CI invokes the bash script.
#
# Guarded patterns (old branding that must not spread):
#   1. "shop v2"           (case-insensitive)  — legacy product line name
#   2. "v2.0"              (literal)          — legacy version line
#   3. "Shop-<digit>"      (literal regex)    — legacy JAR name, e.g. Shop-2.0.0.jar
#
# Allowlist (file path -> reason). Files here are permitted to retain legacy
# branding because they document the migration, credits, upstream attribution,
# or project identity. Any other tracked file containing a guarded pattern
# fails the guard.
#
# Allowlist reasons:
#   - real git tags (v2.0* if they exist)
#   - credits to original Shop by SnowGears
#   - SpigotMC #9628 link
#   - upstream snowgears/Shop issue link
#   - bStats plugin ID 35542
#   - Discord link
#   - repo name TheFlood424K/Shop
$ErrorActionPreference = 'Stop'

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..')
Push-Location $repoRoot | Out-Null

# pattern label -> regex pattern
$patterns = @{
  'shop v2'             = 'shop v2'
  'v2.0'                = 'v2\.0'
  'Shop-<digit> JAR'    = 'Shop-[0-9]'
}

# allowlist: file path -> reason
$allowlist = @{
  'README.md' = 'Credits to original Shop by SnowGears; SpigotMC #9628 link; upstream snowgears/Shop issue link; bStats plugin ID 35542; Discord link; repo name TheFlood424K/Shop; v2.0 migration docs'
  'wiki/home.md' = 'v2.0 modernization docs; SnowGears credits; SpigotMC #9628 link; Discord link; repo name TheFlood424K/Shop'
  'wiki/worldguard.md' = 'v2.0 integration documentation'
  'wiki/trust-players.md' = 'v2.0 feature documentation'
  'wiki/player-instructions.md' = 'v2.0 feature documentation'
  'wiki/permissions.md' = 'v2.0 permissions documentation'
  'wiki/metrics.md' = 'v2.0 metrics; bStats plugin ID 35542'
  'wiki/languageConfigs.md' = 'v2.0 text-formatting documentation'
  'wiki/config.md' = 'v2.0 config documentation; repo name TheFlood424K/Shop'
  'wiki/ast-grep.md' = 'v2.0 static-analysis documentation'
  'MIGRATION_PLAN.md' = 'v2.0 modernization migration plan'
  'CONTRIBUTING.md' = 'v2.0 contribution guide; repo name TheFlood424K/Shop; upstream snowgears/Shop issue link'
  '.wuniq/config.yaml' = 'v2.0 migration line; repo name TheFlood424K/Shop'
  'Shop.wuniq' = 'v2.0 migration line; project name ShopRevanced; repo name TheFlood424K/Shop'
  '.github/agents/shop-implementer.agent.md' = 'Shop v2.0 agent role description'
  '.github/agents/shop-qa.agent.md' = 'Shop v2.0 agent role description'
  '.github/agents/shop-reviewer.agent.md' = 'Shop v2.0 agent role description'
  '.cursor/rules/shop-codequality.mdc' = 'Shop v2.0 code-quality guidelines'
  '.github/skills/shop-plugin-development/SKILL.md' = 'Shop v2.0 skill description for the modernized codebase'
  'PROJECT_BRIEF.md' = 'v2.0 project brief documenting the modernization release line'
}

$failures = 0

# Tracked files only (excludes untracked build output and .git).
$tracked = git ls-files
foreach ($file in $tracked) {
  if ($allowlist.ContainsKey($file)) {
    continue
  }
  if (!(Test-Path -Path $file -PathType Leaf)) {
    continue
  }

  foreach ($label in $patterns.Keys) {
    $pattern = $patterns[$label]
    $caseSensitive = ($label -ne 'shop v2')
    $matches = Select-String -Path $file -Pattern $pattern -CaseSensitive:$caseSensitive -ErrorAction SilentlyContinue
    if ($matches) {
      Write-Host "BRANDING VIOLATION: '$label' found in $file (not in allowlist):"
      foreach ($m in $matches) {
        Write-Host "  $($m.LineNumber): $($m.Line)"
      }
      $failures++
    }
  }
}

Pop-Location | Out-Null

if ($failures -gt 0) {
  Write-Host ""
  Write-Host "CI branding guard failed: $failures file(s) contain old Shop v2.0 branding outside the allowlist."
  Write-Host "Either remove the branding or add the file to the allowlist in $PSCommandPath with a reason."
  exit 1
}

Write-Host "CI branding guard passed: no old Shop v2.0 branding outside the allowlist."
exit 0
