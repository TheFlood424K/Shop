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

# allowlist: file path -> reason. Kept minimal: the docs were rebranded, so
# only the historical wuniq records still legitimately contain legacy strings.
$allowlist = @{
  '.wuniq/config.yaml' = 'historical wuniq migration line record (line: v2.0), kept verbatim'
  'Shop.wuniq' = 'historical wuniq migration line record (line: v2.0), kept verbatim'
}

# The guard scripts contain the guarded strings in their own pattern
# definitions and messages; exclude them from the scan.
$selfScripts = @(
  '.github/scripts/ci-branding-guard.ps1',
  '.github/scripts/ci-branding-guard.sh'
)

$failures = 0

# Tracked files only (excludes untracked build output and .git).
$tracked = git ls-files
foreach ($file in $tracked) {
  if ($selfScripts -contains $file) {
    continue
  }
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
