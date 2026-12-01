#!/usr/bin/env python3
"""Render a color-coded dependency graph (mermaid) from a Maven dependency tree.

Reads the output of ``mvn dependency:tree -DappendOutput=true -DoutputFile=...``,
checks each unique dependency against Maven Central metadata, and writes a
markdown chunk containing a mermaid graph plus status tables.

Color semantics:
  green  up to date
  amber  update available on Maven Central
  red    snapshot dependency (never release-ready)
  gray   not found on Maven Central (local/internal artifact)
  blue   reactor module

Output: markdown chunk at OUT_MD, key=value status lines on stdout.
"""
from __future__ import annotations

import argparse
import pathlib
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor

MAVEN_CENTRAL = "https://repo1.maven.org/maven2"
SCOPES = {"compile", "provided", "runtime", "test", "system", "import"}
MAX_GRAPH_NODES = 60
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
    """Return (module_keys, nodes, edges).

    nodes: key -> {group, artifact, version, scopes, min_depth, is_module}
    edges: set of (parent_key, child_key); parent may be a module key.
    """
    module_keys = set()
    nodes = {}
    edges = set()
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
    return module_keys, nodes, edges


def fetch_latest(group: str, artifact: str):
    """Latest release version on Maven Central, or None when unavailable."""
    url = f"{MAVEN_CENTRAL}/{group.replace('.', '/')}/{artifact}/maven-metadata.xml"
    try:
        with urllib.request.urlopen(url, timeout=10) as resp:
            root = ET.fromstring(resp.read())
        versions = [v.text for v in root.findall("versioning/versions/version") if v.text]
        stable = [v for v in versions if not PRERELEASE_RE.search(v)]
        if not stable:
            return None
        return max(stable, key=vkey)
    except Exception:
        return None


def classify(nodes, module_keys):
    """Attach status/latest to every non-module node."""
    lookup_keys = [k for k, n in nodes.items() if not n["is_module"] and k not in module_keys]
    with ThreadPoolExecutor(max_workers=8) as pool:
        latest_map = dict(zip(lookup_keys, pool.map(
            lambda k: fetch_latest(nodes[k]["group"], nodes[k]["artifact"]), lookup_keys)))
    for key in lookup_keys:
        node = nodes[key]
        latest = latest_map.get(key)
        node["latest"] = latest
        if node["version"].endswith("-SNAPSHOT"):
            node["status"] = "snapshot"
        elif latest is None:
            node["status"] = "unknown"
        elif vkey(latest) > vkey(node["version"]):
            node["status"] = "outdated"
        else:
            node["status"] = "ok"
    return nodes


STATUS_ICON = {"ok": "🟢", "outdated": "🟡", "snapshot": "🔴", "unknown": "⚪"}
STATUS_CLASS = {"ok": "ok", "outdated": "update", "snapshot": "snapshot", "unknown": "unknown"}


def render(module_keys, nodes, edges):
    dep_nodes = {k: n for k, n in nodes.items() if not n["is_module"]}
    total = len(dep_nodes)
    outdated = sorted(
        (n for n in dep_nodes.values() if n["status"] == "outdated"),
        key=lambda n: (n["group"], n["artifact"]))
    errored = [n for n in dep_nodes.values() if n["status"] == "snapshot"]

    included = dep_nodes
    omitted = 0
    if len(dep_nodes) + len(module_keys) > MAX_GRAPH_NODES:
        # Two-stage fallback: direct+first-level transitives, then direct only.
        for max_depth in (1, 0):
            shallow = {k: n for k, n in dep_nodes.items() if n["min_depth"] <= max_depth}
            if len(shallow) + len(module_keys) <= MAX_GRAPH_NODES:
                included = shallow
                omitted = len(dep_nodes) - len(shallow)
                break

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
    for key in sorted(module_keys):
        node = nodes[key]
        label = f"📦 {node['artifact']}"
        lines.append(f'  {node_id(key)}["{label}"]:::module')
    for key in sorted(included):
        node = included[key]
        status = "ok" if key in module_keys else node["status"]
        label = f"{node['artifact']}<br/>{node['version']}"
        lines.append(f'  {node_id(key)}["{label}"]:::{STATUS_CLASS[status]}')
    for parent, child in sorted(edges):
        if parent in ids and child in ids:
            lines.append(f"  {ids[parent]} --> {ids[child]}")
    lines.append("```")

    chunk = []
    chunk.extend(lines)
    chunk.append("")
    chunk.append("🟢 up to date · 🟡 update available · 🔴 snapshot · ⚪ not on Maven Central · 📦 module")
    if omitted:
        chunk.append("")
        chunk.append(f"*{omitted} transitive dependencies omitted for readability.*")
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
    return "\n".join(chunk), total, len(outdated), len(errored)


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
        args.out_status.write_text("total=0\noutdated=0\nerrors=1\n", encoding="utf-8")
        print("total=0")
        print("outdated=0")
        print("errors=1")
        return 0

    module_keys, nodes, edges = parse_tree(args.tree)
    nodes = classify(nodes, module_keys)
    chunk, total, outdated, errored = render(module_keys, nodes, edges)
    args.out_md.write_text(chunk + "\n", encoding="utf-8")
    args.out_status.write_text(f"total={total}\noutdated={outdated}\nerrors={errored}\n", encoding="utf-8")
    print(f"total={total}")
    print(f"outdated={outdated}")
    print(f"errors={errored}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
