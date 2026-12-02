#!/usr/bin/env python3
"""Render a color-coded dependency graph (mermaid) from a Maven dependency tree.

Reads the output of ``mvn dependency:tree -DappendOutput=true -DoutputFile=...``,
checks each unique dependency against the repositories it can actually be
resolved from, and writes a markdown chunk containing a mermaid graph plus
status tables.

Color semantics:
  green  up to date (or verified hosted at the pinned version)
  amber  update available (current -> latest shown in the outdated table)
  red    snapshot dependency (never release-ready)
  gray   not found in any known repository (local/internal artifact)
  blue   reactor module

The summary graph caps itself for readability; every module's complete
dependency tree is rendered as its own collapsible mermaid graph below it, so
nothing is hidden from the report.

Output: markdown chunk at OUT_MD, key=value status lines on stdout.
"""
from __future__ import annotations

import argparse
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor

# Repositories searched in order for each artifact's version metadata. Central
# first (canonical releases), then the ecosystem repos this project actually
# resolves from (see core/pom.xml) so JitPack/CodeMC/EngineHub-only artifacts
# stop showing up as grey.
REPOS = (
    ("Maven Central", "https://repo1.maven.org/maven2"),
    ("PaperMC", "https://repo.papermc.io/repository/maven-public"),
    ("EngineHub", "https://maven.enginehub.org/repo"),
    ("OpenCollab", "https://repo.opencollab.dev/main"),
    ("CodeMC", "https://repo.codemc.io/repository/maven-public"),
    ("JitPack", "https://jitpack.io"),
    ("Modrinth", "https://api.modrinth.com/maven"),
    ("Towny", "https://repo.glaremasters.me/repository/towny"),
    ("BlueColored", "https://repo.bluecolored.de/releases"),
    ("Tcoded", "https://repo.tcoded.com/releases"),
    ("FastStats", "https://repo.faststats.dev/releases"),
    ("Dynmap", "https://repo.mikeprimm.com"),
    ("Essentials", "https://ci.ender.zone/plugin/repository/everything"),
)
SCOPES = {"compile", "provided", "runtime", "test", "system", "import"}
MAX_OVERVIEW_NODES = 80   # summary-graph cap; full trees are collapsible below
MAX_TREE_NODES = 250      # per-module tree cap before a depth-based fallback
PRERELEASE_RE = re.compile(
    r"(?i)(^r\d+$|[-.](alpha|a|beta|b|milestone|m|mr|cr|rc|ea|snapshot|preview|dev)[-.\d]*$)")
COORD_RE = re.compile(r"^([\w.$-]+):([\w.$-]+):([\w-]+)(?::([\w.$-]+))?(?::([\w.$-]+))?(?::([\w.$-]+))?")


def vkey(version: str):
    """Maven-ish version ordering key."""
    key = []
    for part in re.split(r"[.\-_+]", version.strip().lower()):
        if part.isdigit():
            key.append((1, int(part), ""))
        elif part in ("snapshot", "dev"):
            key.append((0, 0, part))
        elif part in ("alpha", "a"):
            key.append((0, 1, part))
        elif part in ("beta", "b"):
            key.append((0, 2, part))
        elif part in ("milestone", "m"):
            key.append((0, 3, part))
        elif part in ("preview", "ea"):
            key.append((0, 4, part))
        elif part in ("cr", "rc"):
            key.append((0, 5, part))
        elif part in ("final", "ga", "release", "stable"):
            key.append((1, 0, part))
        else:
            # Unknown qualifiers rank below real numbers but above nothing,
            # so ancient artifacts like "r09" never beat "33.6.0-jre".
            key.append((1, -1, part))
    return key


def parse_coords(raw: str):
    """Parse 'g:a:type[:classifier]:version[:scope]' with optional ' -> x'."""
    text = raw.split(" -> ")[-1].strip()
    text = text.split()[0]
    parts = text.split(":")
    if len(parts) < 4:
        return None
    group, artifact = parts[0], parts[1]
    if parts[-1] in SCOPES:
        version, scope = parts[-2], parts[-1]
    else:
        version, scope = parts[-1], "compile"
    return group, artifact, version, scope


def parse_tree(path: pathlib.Path):
    """Return (module_keys, nodes, edges, module_edges).

    nodes: key -> {group, artifact, version, scopes, min_depth, is_module}
    edges: set of (parent_key, child_key); parent may be a module key.
    module_edges: module key -> the edges captured inside that module's tree,
    so each module's complete subtree can be rendered on its own.
    """
    module_keys = set()
    nodes = {}
    edges = set()
    module_edges = {}  # module key -> edges captured under that module's tree
    stack = []  # (depth, key)
    current_root = None
    for raw in path.read_text(encoding="utf-8", errors="replace").splitlines():
        line = raw.replace("[INFO] ", "").rstrip()
        if not line.strip():
            continue
        child = re.match(r"^((?:[| ]{3})*)([+\\])- (.+)$", line)
        if child:
            depth = len(child.group(1)) // 3
            coords = parse_coords(child.group(3))
            if coords is None:
                continue
            group, artifact, version, scope = coords
            key = f"{group}:{artifact}:{version}"
            node = nodes.setdefault(key, {
                "group": group, "artifact": artifact, "version": version,
                "scopes": set(), "min_depth": depth, "is_module": False,
            })
            node["scopes"].add(scope)
            node["min_depth"] = min(node["min_depth"], depth)
            parent = stack[depth - 1][1] if stack and depth - 1 < len(stack) and depth > 0 else current_root
            if parent:
                edges.add((parent, key))
                if current_root is not None:
                    module_edges.setdefault(current_root, set()).add((parent, key))
            stack = stack[:depth]
            stack.append((depth, key))
            continue
        coords = parse_coords(line.strip())
        if coords is None:
            continue
        group, artifact, version, scope = coords
        key = f"{group}:{artifact}:{version}"
        module_keys.add(key)
        nodes.setdefault(key, {
            "group": group, "artifact": artifact, "version": version,
            "scopes": set(), "min_depth": -1, "is_module": True,
        })
        current_root = key
        stack = []
    return module_keys, nodes, edges, module_edges


# Several ecosystem repos (EngineHub, tcoded, faststats, dynmap's) answer 403
# to urllib's default User-Agent but serve curl-style requests fine.
USER_AGENT = "Shop-dep-graph (+https://github.com/TheFlood424K/Shop CI)"
RETRYABLE_STATUS = frozenset({429, 500, 502, 503, 504})


def http_get(url: str, timeout: float = 10):
    """GET a URL with a UA the ecosystem repos accept; returns the body."""
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def fetch_versions(group: str, artifact: str, version: str):
    """(found, latest, repo) for a dependency, or ("unknown", None, None).

    Each repo is asked for version metadata; a 404 (or any non-transient
    error) means "not hosted here" and moves to the next repo, while 429/5xx
    is retried with backoff so a rate-limit blip never turns a normal
    dependency grey. When a repo hosts the artifact without publishing
    metadata (dynmap's repo, for example), the pinned version's POM is probed
    directly and the dependency counts as verified ("hosted", no latest
    known).
    """
    suffix = f"{group.replace('.', '/')}/{artifact}"
    for _, base in REPOS:
        url = f"{base}/{suffix}/maven-metadata.xml"
        for attempt in (1, 2, 3):
            try:
                root = ET.fromstring(http_get(url))
                versions = [v.text for v in root.findall("versioning/versions/version") if v.text]
                stable = [v for v in versions if not PRERELEASE_RE.search(v)]
                if stable:
                    return "found", max(stable, key=vkey), base
                if versions:
                    return "found", max(versions, key=vkey), base
                break  # metadata present but empty; try the next repo
            except urllib.error.HTTPError as exc:
                if exc.code not in RETRYABLE_STATUS or attempt == 3:
                    break
                retry_after = (exc.headers or {}).get("Retry-After", "")
                delay = float(retry_after) if retry_after.strip().isdigit() else 0.5 * attempt
                time.sleep(min(delay, 5.0))
            except Exception:
                if attempt == 3:
                    break
                time.sleep(0.5 * attempt)
    # No metadata anywhere: verify the pinned version exists on some repo.
    for _, base in REPOS:
        pom = f"{base}/{suffix}/{version}/{artifact}-{version}.pom"
        try:
            http_get(pom)
            return "hosted", None, base
        except Exception:
            pass
    return "unknown", None, None


def classify(nodes, module_keys):
    """Attach status/latest/repo to every non-module node."""
    lookup_keys = [k for k, n in nodes.items() if not n["is_module"] and k not in module_keys]
    with ThreadPoolExecutor(max_workers=10) as pool:
        meta = dict(zip(lookup_keys, pool.map(
            lambda k: fetch_versions(nodes[k]["group"], nodes[k]["artifact"], nodes[k]["version"]),
            lookup_keys)))
    for key in lookup_keys:
        node = nodes[key]
        found, latest, repo = meta.get(key, ("unknown", None, None))
        node["repo"] = repo
        node["latest"] = latest
        if node["version"].endswith("-SNAPSHOT"):
            node["status"] = "snapshot"
        elif found == "unknown":
            node["status"] = "unknown"
        elif latest is not None and vkey(latest) > vkey(node["version"]):
            node["status"] = "outdated"
        else:
            node["status"] = "ok"
    return nodes


STATUS_ICON = {"ok": "🟢", "outdated": "🟡", "snapshot": "🔴", "unknown": "⚪"}
STATUS_CLASS = {"ok": "ok", "outdated": "update", "snapshot": "snapshot", "unknown": "unknown"}
LEGEND = "🟢 up to date · 🟡 update available · 🔴 snapshot · ⚪ not in any known repository · 📦 module"


def graph_lines(nodes, module_keys, node_map, edges):
    """Mermaid body for one graph; node ids are local to the returned graph."""
    ids = {}
    counter = [0]

    def node_id(key):
        if key not in ids:
            counter[0] += 1
            ids[key] = f"n{counter[0]}"
        return ids[key]

    lines = ["```mermaid", "graph LR"]
    lines.append("  classDef module fill:#0969da,stroke:#0550ae,color:#ffffff")
    lines.append("  classDef ok fill:#1a7f37,stroke:#0f5323,color:#ffffff")
    lines.append("  classDef update fill:#bf8700,stroke:#7d5800,color:#ffffff")
    lines.append("  classDef snapshot fill:#cf222e,stroke:#a40e26,color:#ffffff")
    lines.append("  classDef unknown fill:#57606a,stroke:#32383f,color:#ffffff")
    for key in sorted(set(module_keys) | set(node_map)):
        node = nodes[key]
        if node["is_module"]:
            lines.append(f'  {node_id(key)}["📦 {node["artifact"]}"]:::module')
        else:
            label = f"{node['artifact']}<br/>{node['version']}"
            lines.append(f'  {node_id(key)}["{label}"]:::{STATUS_CLASS[node["status"]]}')
    for parent, child in sorted(edges):
        if parent in ids and child in ids:
            lines.append(f"  {ids[parent]} --> {ids[child]}")
    lines.append("```")
    return lines


def shallow_fit(node_map, module_keys, cap):
    """Trim to direct+first-level (then direct-only) deps when cap is exceeded."""
    if len(node_map) + len(module_keys) <= cap:
        return node_map, 0
    for max_depth in (1, 0):
        shallow = {k: n for k, n in node_map.items() if n["min_depth"] <= max_depth}
        if len(shallow) + len(module_keys) <= cap:
            return shallow, len(node_map) - len(shallow)
    return node_map, 0


def module_tree_chunk(mkey, nodes, medges):
    """One collapsible <details> block with a module's complete dependency tree."""
    subtree_keys = {mkey} | {k for edge in medges for k in edge}
    tree_map = {k: nodes[k] for k in subtree_keys if k != mkey}
    tree_map, tree_omitted = shallow_fit(tree_map, {mkey}, MAX_TREE_NODES)
    dep_count = sum(1 for k in tree_map if not nodes[k]["is_module"])
    out_count = sum(1 for k, n in tree_map.items() if n.get("status") == "outdated")
    snap_count = sum(1 for k, n in tree_map.items() if n.get("status") == "snapshot")
    module = nodes[mkey]
    lines = [
        f"<details><summary>📦 {module['artifact']}:{module['version']} — "
        f"{dep_count} deps · {out_count} outdated · {snap_count} snapshot</summary>",
        "",
    ]
    lines.extend(graph_lines(nodes, {mkey}, tree_map, medges))
    if tree_omitted:
        lines.append("")
        lines.append(f"*{tree_omitted} deeper transitive dependencies omitted from this tree.*")
    lines.extend(["", "</details>"])
    return lines


def render(module_keys, nodes, edges, module_edges):
    dep_nodes = {k: n for k, n in nodes.items() if not n["is_module"]}
    total = len(dep_nodes)
    outdated = sorted(
        (n for n in dep_nodes.values() if n["status"] == "outdated"),
        key=lambda n: (n["group"], n["artifact"]))
    errored = [n for n in dep_nodes.values() if n["status"] == "snapshot"]
    unknown = sorted(
        (n for n in dep_nodes.values() if n["status"] == "unknown"),
        key=lambda n: (n["group"], n["artifact"]))

    included, omitted = shallow_fit(dep_nodes, module_keys, MAX_OVERVIEW_NODES)
    chunk = graph_lines(nodes, module_keys, included, edges)
    chunk.append("")
    chunk.append(LEGEND)
    if omitted:
        chunk.append("")
        chunk.append(f"*{omitted} deeper transitive dependencies are omitted from the summary "
                     "graph — expand a module tree below to see them.*")
    if outdated:
        chunk.append("")
        chunk.append(f"<details><summary>🔄 Outdated dependencies ({len(outdated)})</summary>")
        chunk.append("")
        chunk.append("| Dependency | Current | Latest |")
        chunk.append("| --- | --- | --- |")
        for node in outdated:
            chunk.append(f"| `{node['group']}:{node['artifact']}` | {node['version']} | **{node['latest']}** |")
        chunk.append("")
        chunk.append("</details>")
    if errored:
        chunk.append("")
        chunk.append(f"<details><summary>🔴 Snapshot dependencies ({len(errored)})</summary>")
        chunk.append("")
        for node in sorted(errored, key=lambda n: (n["group"], n["artifact"])):
            chunk.append(f"- `{node['group']}:{node['artifact']}:{node['version']}` — pin a stable release")
        chunk.append("")
        chunk.append("</details>")
    if unknown:
        chunk.append("")
        chunk.append(f"<details><summary>⚪ Not found in any known repository ({len(unknown)})</summary>")
        chunk.append("")
        chunk.append("Searched: " + ", ".join(name for name, _ in REPOS) + ".")
        chunk.append("")
        for node in unknown:
            chunk.append(f"- `{node['group']}:{node['artifact']}:{node['version']}`")
        chunk.append("")
        chunk.append("</details>")

    for mkey in sorted(module_keys, key=lambda k: nodes[k]["artifact"]):
        chunk.append("")
        chunk.extend(module_tree_chunk(mkey, nodes, module_edges.get(mkey, set())))

    chunk.append("")
    chunk.append(f"<details><summary>All {total} dependencies</summary>")
    chunk.append("")
    chunk.append("| Dependency | Version | Scope | Status |")
    chunk.append("| --- | --- | --- | --- |")
    for key in sorted(dep_nodes, key=lambda k: (dep_nodes[k]["group"], dep_nodes[k]["artifact"], dep_nodes[k]["version"])):
        node = dep_nodes[key]
        scopes = ", ".join(sorted(node["scopes"]))
        icon = STATUS_ICON[node["status"]]
        extra = f" → {node['latest']}" if node["status"] == "outdated" else ""
        chunk.append(f"| `{node['group']}:{node['artifact']}` | {node['version']} | {scopes} | {icon}{extra} |")
    chunk.append("")
    chunk.append("</details>")
    return "\n".join(chunk), total, len(outdated), len(errored), len(unknown)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Render dependency graph report.")
    parser.add_argument("tree", type=pathlib.Path, help="dependency:tree output file")
    parser.add_argument("out_md", type=pathlib.Path, help="markdown chunk to write")
    parser.add_argument("out_status", type=pathlib.Path, help="key=value status file")
    args = parser.parse_args(argv)

    if not args.tree.exists():
        args.out_md.write_text(
            "> :x: **Dependency graph unavailable** — `dependency:tree` produced no output.\n",
            encoding="utf-8")
        args.out_status.write_text("total=0\noutdated=0\nerrors=1\nunknown=0\n", encoding="utf-8")
        print("total=0")
        print("outdated=0")
        print("errors=1")
        print("unknown=0")
        return 0

    module_keys, nodes, edges, module_edges = parse_tree(args.tree)
    nodes = classify(nodes, module_keys)
    chunk, total, outdated, errored, unknown = render(module_keys, nodes, edges, module_edges)
    args.out_md.write_text(chunk + "\n", encoding="utf-8")
    args.out_status.write_text(
        f"total={total}\noutdated={outdated}\nerrors={errored}\nunknown={unknown}\n", encoding="utf-8")
    print(f"total={total}")
    print(f"outdated={outdated}")
    print(f"errors={errored}")
    print(f"unknown={unknown}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
