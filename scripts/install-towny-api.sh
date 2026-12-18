#!/usr/bin/env bash
set -euo pipefail

# Installs the Towny API jar into the local Maven repository under the coordinates we use for compilation:
#   com.palmergames.bukkit.towny:towny:${TOWNY_VERSION}
#
# Why this exists:
# - Our core module depends on Towny's API for compilation (optional runtime integration, scope=provided).
# - Towny artifacts are hosted on repo.glaremasters.me, which is intermittently unreachable from CI runners
#   ("Could not transfer artifact ... from/to towny-repo"). Cold CI caches then fail with
#   "Could not resolve dependencies ... com.palmergames.bukkit.towny:towny:jar:<version>".
# - Towny publishes the API jar as a GitHub Release asset, which is stable and reachable.
#
# This installs that jar as a "provided" compile-time dependency with a generated (dependency-less) POM. We only
# need the com.palmergames.bukkit.towny.* API classes to compile; the runtime plugin still supplies the real impl.

# The Maven coordinate version we want present locally (must match <towny.version> in shop-core/pom.xml).
TOWNY_VERSION="${TOWNY_VERSION:-0.103.2.16}"

GROUP_ID="com.palmergames.bukkit.towny"
ARTIFACT_ID="towny"
PACKAGING="jar"

# Towny GitHub releases use a bare "<version>" tag and ship the jar "towny-<version>.jar".
DOWNLOAD_URL="https://github.com/TownyAdvanced/Towny/releases/download/${TOWNY_VERSION}/towny-${TOWNY_VERSION}.jar"

LOCAL_REPO="${MAVEN_LOCAL_REPO:-$HOME/.m2/repository}"
DEST_DIR="${LOCAL_REPO}/${GROUP_ID//.//}/${ARTIFACT_ID}/${TOWNY_VERSION}"
DEST_JAR="${DEST_DIR}/${ARTIFACT_ID}-${TOWNY_VERSION}.jar"
DEST_POM="${DEST_DIR}/${ARTIFACT_ID}-${TOWNY_VERSION}.pom"

tmp_dir="$(mktemp -d)"
trap 'rm -rf "${tmp_dir}"' EXIT

jar_path="${tmp_dir}/towny-${TOWNY_VERSION}.jar"

echo "Downloading Towny from: ${DOWNLOAD_URL}"
curl -fsSL --retry 3 --retry-delay 2 --max-time 120 -o "${jar_path}" "${DOWNLOAD_URL}"

# Always reinstall from scratch. A stale cache can hold a POM with dependencies that are
# unresolvable in CI; install-file with -DgeneratePom=true does not overwrite an existing POM.
rm -rf "${DEST_DIR}"
mkdir -p "${DEST_DIR}"

echo "Installing into Maven local repo (${LOCAL_REPO}) as ${GROUP_ID}:${ARTIFACT_ID}:${TOWNY_VERSION}"
mvn -B -q \
  -Dmaven.repo.local="${LOCAL_REPO}" \
  org.apache.maven.plugins:maven-install-plugin:3.1.4:install-file \
  -DgroupId="${GROUP_ID}" \
  -DartifactId="${ARTIFACT_ID}" \
  -Dversion="${TOWNY_VERSION}" \
  -Dpackaging="${PACKAGING}" \
  -Dfile="${jar_path}" \
  -DgeneratePom=true

echo "Installed: ${DEST_JAR}"
