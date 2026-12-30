#!/usr/bin/env python3
"""Render a color-coded dependency report from a Maven dependency tree.

Reads the output of ``mvn dependency:tree -DappendOutput=true -DoutputFile=...``,
checks each unique dependency against the repositories it can actually be
resolved from, and writes a markdown chunk containing per-module dependency
trees plus status tables.

Status semantics:
  green  up to date (or verified hosted at the pinned version). Snapshots
         count as up to date unless a newer *stable* release exists.
  amber  update available (current -> latest shown in the outdated table)
  gray   not found in any known repository (local/internal artifact)
  blue   reactor module

There is no flat summary graph and no mermaid: every reactor module renders
as its own collapsible <details> block containing a monospace text tree of
its direct dependencies plus a nested collapsible text subtree per branch.
Text trees expand without re-rendering images, so page scroll position is
never reset.

Output: markdown chunk at OUT_MD, key=value status lines on stdout.
"""
from __future__ import annotations

import argparse
import json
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
MAX_TREE_NODES = 250      # per-subtree cap before a depth-based fallback
PRERELEASE_RE = re.compile(
    r"(?i)(^r\d+$|[-.](alpha|a|beta|b|milestone|m|mr|cr|rc|ea|snapshot|preview|dev)[-.\d]*$)")
COORD_RE = re.compile(r"^([\w.$-]+):([\w.$-]+):([\w-]+)(?::([\w.$-]+))?(?::([\w.$-]+))?(?::([\w.$-]+))?")

# The plugin targets Minecraft 26.2; never recommend an API update beyond it.
MC_VERSION_CAP = "26.2"
PAPER_API_COORD = "io.papermc.paper:paper-api"

# OSV vulnerability database — no auth required, Maven ecosystem supported.
OSV_API_URL = "https://api.osv.dev/v1/query"
# Severities that fail CI when an outdated dependency is affected.
CRITICAL_SEVERITIES = frozenset({"CRITICAL", "HIGH"})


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
    module_edges: module key -> set of (parent, child, scope) captured inside
    that module's tree, so each module's complete subtree can be rendered on
    its own.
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
                    me = module_edges.setdefault(current_root, set())
                    if not any(p == parent and c == key for p, c, _ in me):
                        me.add((parent, key, scope))
            stack = stack[:depth]
            stack.append((depth, key))
            continue
        coords = parse_coords(line.strip())
        if coords is None:
            continue
        group, artifact, version, scope = coords
        key = f"{group}:{artifact}:{version}"
        module_keys.add(key)
        # A module may appear as a dependency before its own tree section;
        # setdefault alone would leave it flagged as a plain dependency.
        nodes.setdefault(key, {
            "group": group, "artifact": artifact, "version": version,
            "scopes": set(), "min_depth": -1, "is_module": True,
        })
        nodes[key]["is_module"] = True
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
                    # Hosted, but only prereleases published: never hold a
                    # pinned release or snapshot hostage to a prerelease.
                    return "found", None, base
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


def osv_query(group: str, artifact: str, version: str) -> list[dict]:
    """Query OSV for vulnerabilities affecting a Maven package version.

    Returns a list of vulnerability dicts (may be empty). Each dict has at
    least ``id`` and ``severity`` (list of {type, score, value}).
    """
    body = {
        "package": {
            "ecosystem": "Maven",
            "name": f"{group}:{artifact}",
            "version": version,
        }
    }
    data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(
        OSV_API_URL,
        data=data,
        headers={"Content-Type": "application/json", "User-Agent": USER_AGENT},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            result = json.loads(resp.read().decode("utf-8"))
    except Exception:
        return []
    vulns = result.get("vulns", []) or []
    out = []
    for v in vulns:
        severity = []
        for s in (v.get("severity") or []):
            severity.append({"type": s.get("type"), "score": s.get("score"), "value": s.get("value")})
        out.append({"id": v.get("id"), "severity": severity, "summary": v.get("summary", "")})
    return out


def has_critical_vuln(vulns: list[dict]) -> bool:
    """True if any OSV vulnerability has a CRITICAL/HIGH severity or CVSS >= 9.0."""
    for v in vulns:
        for s in v.get("severity", []):
            val = s.get("value", "")
            if val in CRITICAL_SEVERITIES:
                return True
            try:
                if float(val) >= 9.0:
                    return True
            except (TypeError, ValueError):
                pass
    return False


def find_collapsible_modules(module_keys, nodes, module_edges):
    """Return module keys that should be collapsed into their dependent.

    A module is collapsible when it has no direct dependencies of its own
    (leaf module) but appears as a dependency of another reactor module.
    """
    # Modules that appear as a child (dependency) inside another module's tree.
    depended_upon: set[str] = set()
    for mkey, medges in module_edges.items():
        for parent, child, _scope in medges:
            if parent != mkey and child in module_keys:
                depended_upon.add(child)

    collapsible: set[str] = set()
    for mkey in depended_upon:
        medges = module_edges.get(mkey, set())
        # Leaf: no edge where this module is the parent of another node.
        has_children = any(parent == mkey for parent, _, _ in medges)
        if not has_children:
            collapsible.add(mkey)
    return collapsible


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
        node["security"] = []  # OSV vulnerabilities, if any
        node["security_critical"] = False
        # A snapshot is only flagged when a newer *stable* release exists;
        # comparison ignores the -SNAPSHOT suffix so 2.2.5-SNAPSHOT vs the
        # published 2.2.5 stays green.
        base_version = node["version"].removesuffix("-SNAPSHOT")

        # Cap API update recommendations at the plugin's target MC version.
        if f"{node['group']}:{node['artifact']}" == PAPER_API_COORD and latest is not None:
            if vkey(latest) > vkey(MC_VERSION_CAP):
                latest = MC_VERSION_CAP

        if found == "unknown":
            node["status"] = "unknown"
        elif latest is not None and vkey(latest) > vkey(base_version):
            node["status"] = "outdated"
            # Only check OSV for outdated deps — a current dep isn't an issue.
            for vuln in osv_query(node["group"], node["artifact"], node["version"]):
                node["security"].append(vuln)
                if has_critical_vuln([vuln]):
                    node["security_critical"] = True
        else:
            node["status"] = "ok"
    return nodes

STATUS_ICON = {"ok": "🟢", "outdated": "🟡", "unknown": "⚪", "security": "🔴"}
LEGEND = (
    "🟢 up to date · 🟡 update available · ⚪ not in any known repository · "
    "🔴 critical security advisory · 📦 module · Snapshots stay green unless a newer stable release exists")


def module_details(mkey, nodes, medges):
    """One collapsible <details> block with a module's dependency tree.

    Direct dependencies render in a monospace text tree (never mermaid, so
    expanding never re-renders images or resets scroll position), then each
    branch with transitive dependencies nests a collapsible <details>
    subtree. Shared transitive dependencies are claimed by their first
    parent (alphabetical) so every dependency renders exactly once.
    """
    children: dict[str, list[tuple[str, str]]] = {}
    for parent, child, scope in medges:
        kids = children.setdefault(parent, [])
        if all(c != child for c, _ in kids):
            kids.append((child, scope))
    for kids in children.values():
        kids.sort(key=lambda cs: (nodes[cs[0]]["artifact"], nodes[cs[0]]["group"], nodes[cs[0]]["version"]))

    claimed: dict[str, str] = {}

    def node_line(node, scope):
        icon = "📦" if node["is_module"] else STATUS_ICON[node["status"]]
        text = f"{icon} {node['artifact']} {node['version']}"
        if node.get("status") == "outdated":
            text += f" → {node['latest']}"
        if scope and scope != "compile":
            text += f" · {scope}"
        return text

    def collect(root, max_depth):
        keys = {root}
        frontier = [root]
        depth = 0
        while frontier and (max_depth is None or depth < max_depth):
            nxt = []
            for key in frontier:
                for child, _ in children.get(key, ()):
                    if child in keys or child in claimed:
                        continue
                    keys.add(child)
                    nxt.append(child)
            frontier = nxt
            depth += 1
        return keys, max_depth

    def branch_stats(branch, root):
        b_deps = sum(1 for k in branch if k != root and not nodes[k]["is_module"])
        b_out = sum(1 for k in branch if k != root and not nodes[k]["is_module"]
                    and nodes[k].get("status") == "outdated")
        return b_deps, b_out

    tree_keys = {mkey} | {child for _, child, _ in medges}
    dep_count = sum(1 for k in tree_keys if not nodes[k]["is_module"])
    out_count = sum(1 for k in tree_keys if not nodes[k]["is_module"] and nodes[k].get("status") == "outdated")
    module = nodes[mkey]
    lines = [
        f"<details><summary>📦 {module['artifact']}:{module['version']} — "
        f"{dep_count} deps · {out_count} outdated</summary>",
        "",
    ]

    direct = children.get(mkey, [])
    if not direct:
        lines.append("*No dependencies.*")
        lines.extend(["", "</details>"])
        return lines

    lines.append("Direct dependencies:")
    lines.append("")
    lines.append("```text")
    for child, scope in direct:
        lines.append(node_line(nodes[child], scope))
    lines.append("```")

    # Disambiguate branch labels when two direct deps share an artifact name.
    name_counts: dict[str, int] = {}
    for child, _ in direct:
        name_counts[nodes[child]["artifact"]] = name_counts.get(nodes[child]["artifact"], 0) + 1

    shared = 0
    for root, scope in direct:
        branch, cap = collect(root, None)
        if len(branch) > MAX_TREE_NODES:
            for depth in (6, 5, 4, 3, 2, 1):
                branch, cap = collect(root, depth)
                if len(branch) <= MAX_TREE_NODES:
                    break
        root_node = nodes[root]
        if len(branch) == 1 and not root_node["is_module"]:
            continue  # leaf, or fully claimed by an earlier branch
        label = root_node["artifact"]
        if name_counts[label] > 1:
            label = f"{label} ({root_node['group'].rsplit('.', 1)[-1]})"
        b_deps, b_out = branch_stats(branch, root)
        summary = f"{b_deps} deps"
        if b_out:
            summary += f" · {b_out} outdated"
        icon = "📦 " if root_node["is_module"] else ""
        lines.append("")
        lines.append(f"<details><summary>{icon}{label} {root_node['version']} — {summary}</summary>")
        lines.append("")
        lines.append("```text")
        lines.append(node_line(root_node, scope))
        claimed[root] = label

        def walk(key, prefix, depth, cap, label):
            nonlocal shared
            kids = children.get(key, ())
            for i, (child, cscope) in enumerate(kids):
                last = i == len(kids) - 1
                marker = "└─ " if last else "├─ "
                pad = "   " if last else "│  "
                child_node = nodes[child]
                if child in claimed:
                    shared += 1
                    lines.append(f"{prefix}{marker}{node_line(child_node, cscope)} · shared with {claimed[child]}")
                    continue
                claimed[child] = label
                lines.append(f"{prefix}{marker}{node_line(child_node, cscope)}")
                if cap is None or depth < cap:
                    walk(child, prefix + pad, depth + 1, cap, label)

        walk(root, "", 0, cap, label)
        lines.append("```")
        lines.extend(["", "</details>"])
    if shared:
        lines.append("")
        lines.append("*Shared transitive dependencies appear once, under their first parent.*")
    lines.extend(["", "</details>"])
    return lines


def render(module_keys, nodes, module_edges, collapsible_modules):
    dep_nodes = {k: n for k, n in nodes.items() if not n["is_module"]}
    total = len(dep_nodes)
    outdated = sorted(
        (n for n in dep_nodes.values() if n["status"] == "outdated"),
        key=lambda n: (n["group"], n["artifact"]))
    errored = [n for n in dep_nodes.values()
               if n["status"] == "outdated" and n["version"].endswith("-SNAPSHOT")]
    unknown = sorted(
        (n for n in dep_nodes.values() if n["status"] == "unknown"),
        key=lambda n: (n["group"], n["artifact"]))
    security = sorted(
        (n for n in dep_nodes.values() if n.get("security_critical")),
        key=lambda n: (n["group"], n["artifact"]))

    chunk = [LEGEND]
    chunk.append("")
    chunk.append("*Expand a module below for its full dependency tree; branches collapse individually.*")

    if security:
        chunk.append("")
        chunk.append(f"<details><summary>🔴 Critical security advisories ({len(security)})</summary>")
        chunk.append("")
        chunk.append("| Dependency | Version | Advisory | Severity |")
        chunk.append("| --- | --- | --- | --- |")
        for node in security:
            adv = "; ".join(v["id"] for v in node["security"])
            sev = "; ".join(
                f"{s.get('type','')} {s.get('value','')}" for v in node["security"] for s in v.get("severity", []))
            chunk.append(f"| `{node['group']}:{node['artifact']}` | {node['version']} | {adv} | {sev} |")
        chunk.append("")
        chunk.append("</details>")

    if outdated:
        chunk.append("")
        chunk.append(f"<details><summary>🔄 Outdated dependencies ({len(outdated)})</summary>")
        chunk.append("")
        chunk.append("| Dependency | Current | Latest | Depth |")
        chunk.append("| --- | --- | --- | --- |")
        for node in outdated:
            depth_label = "direct" if node["min_depth"] == 0 else "transitive"
            chunk.append(f"| `{node['group']}:{node['artifact']}` | {node['version']} | **{node['latest']}** | {depth_label} |")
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

    # Render only non-collapsible modules as separate blocks; collapsible
    # leaf modules appear as 📦 lines inside their dependent's tree instead.
    for mkey in sorted(module_keys, key=lambda k: nodes[k]["artifact"]):
        if mkey in collapsible_modules:
            continue
        chunk.append("")
        chunk.extend(module_details(mkey, nodes, module_edges.get(mkey, set())))

    # AI fix prompts for every outdated / security-critical dependency.
    issues = []
    for node in security:
        issues.append(("security", node))
    for node in outdated:
        if not node.get("security_critical"):
            issues.append(("outdated", node))

    def depth_label(node):
        return "direct" if node["min_depth"] == 0 else "transitive"

    def copilot_fix_link(nodes, label):
        coords = "%20".join(f"{n['group']}:{n['artifact']}" for n in nodes)
        return f"[🔧 {label}](https://github.com/TheFlood424K/Shop/copilot?fix={coords})"

    def render_prompt_block(title, prompt, nodes, link_label):
        chunk.append(f"### {title}")
        chunk.append("")
        chunk.append("```text")
        chunk.append(prompt)
        chunk.append("```")
        chunk.append("")
        chunk.append(copilot_fix_link(nodes, link_label))
        chunk.append("")

    if issues:
        chunk.append("")
        chunk.append("<details><summary>🤖 AI fix prompts</summary>")
        chunk.append("")
        chunk.append("Copy a prompt below to ask an AI assistant how to fix the issue, "
                     "or click **Fix in cloud** to open GitHub Copilot with the issue pre-filled. "
                     "Batch prompts fix several issues at once; individual prompts follow below them.")
        chunk.append("")
        if security:
            lines = []
            for node in security:
                coord = f"{node['group']}:{node['artifact']}"
                adv = "; ".join(v["id"] for v in node["security"])
                lines.append(f"- `{coord}` ({depth_label(node)}) version {node['version']} is affected by: {adv}")
            prompt = ("Fix all critical security vulnerabilities in the Shop Minecraft plugin. "
                      "The following dependencies are affected:\n"
                      + "\n".join(lines) + "\n"
                      "Update each one to the latest secure version (not exceeding paper-api 26.2) "
                      "in all pom.xml files, then run `mvn clean verify` to confirm the build passes.")
            render_prompt_block("🔴 Batch: all critical security advisories", prompt, security, "Fix all in cloud")
        batch_size = 10
        for label_prefix, group in (
                ("direct", [n for n in outdated if n["min_depth"] == 0 and not n.get("security_critical")]),
                ("transitive", [n for n in outdated if n["min_depth"] != 0 and not n.get("security_critical")])):
            if not group:
                continue
            for start in range(0, len(group), batch_size):
                batch = group[start:start + batch_size]
                first, last = start + 1, start + len(batch)
                lines = [f"- `{n['group']}:{n['artifact']}` {n['version']} → {n['latest']}" for n in batch]
                if label_prefix == "direct":
                    prompt = ("Update the following direct dependencies in the Shop Minecraft plugin's "
                              "pom.xml files (do not exceed paper-api 26.2):\n"
                              + "\n".join(lines) + "\n"
                              "Update each one to its latest version, then run `mvn clean verify` to "
                              "confirm the build passes.")
                else:
                    prompt = ("The following transitive dependencies in the Shop Minecraft plugin are "
                              "outdated (do not exceed paper-api 26.2):\n"
                              + "\n".join(lines) + "\n"
                              "Upgrade the parent dependency that pulls each one in where possible; "
                              "otherwise pin the newer version via <dependencyManagement> in the root "
                              "pom.xml. Then run `mvn clean verify` to confirm the build passes.")
                render_prompt_block(
                    f"🟡 Batch: {label_prefix} outdated dependencies ({first}–{last} of {len(group)})",
                    prompt, batch, "Fix batch in cloud")
        chunk.append("### Individual issues")
        chunk.append("")
        for kind, node in issues:
            coord = f"{node['group']}:{node['artifact']}"
            if kind == "security":
                adv = "; ".join(v["id"] for v in node["security"])
                prompt = (f"Fix a critical security vulnerability in the Shop Minecraft plugin. "
                          f"The {depth_label(node)} dependency `{coord}` version {node['version']} "
                          f"is affected by: {adv}. "
                          f"Update it to the latest secure version (not exceeding paper-api 26.2) "
                          f"in all pom.xml files, then run `mvn clean verify` to confirm the build passes.")
                title = f"🔴 {coord}"
            else:
                prompt = (f"Update the {depth_label(node)} dependency `{coord}` from version "
                          f"{node['version']} to {node['latest']} in the Shop Minecraft plugin's "
                          f"pom.xml files (do not exceed paper-api 26.2), then run `mvn clean verify` "
                          f"to confirm the build passes.")
                title = f"🟡 {coord} ({node['version']} → {node['latest']})"
            chunk.append(f"### {title} · {depth_label(node)}")
            chunk.append("")
            chunk.append("```text")
            chunk.append(prompt)
            chunk.append("```")
            chunk.append("")
            chunk.append(f"[🔧 Fix in cloud](https://github.com/TheFlood424K/Shop/copilot?fix={coord}%20{node['version']}%20→%20{node['latest']})")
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
        if node.get("security_critical"):
            icon = STATUS_ICON["security"]
        else:
            icon = STATUS_ICON[node["status"]]
        extra = f" → {node['latest']}" if node["status"] == "outdated" else ""
        chunk.append(f"| `{node['group']}:{node['artifact']}` | {node['version']} | {scopes} | {icon}{extra} |")
    chunk.append("")
    chunk.append("</details>")
    return "\n".join(chunk), total, len(outdated), len(errored), len(unknown), len(security)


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
        args.out_status.write_text("total=0\noutdated=0\nerrors=1\nunknown=0\nsecurity=0\n", encoding="utf-8")
        print("total=0")
        print("outdated=0")
        print("errors=1")
        print("unknown=0")
        print("security=0")
        return 0

    module_keys, nodes, _, module_edges = parse_tree(args.tree)
    nodes = classify(nodes, module_keys)
    collapsible = find_collapsible_modules(module_keys, nodes, module_edges)
    chunk, total, outdated, errored, unknown, security = render(
        module_keys, nodes, module_edges, collapsible)
    args.out_md.write_text(chunk + "\n", encoding="utf-8")
    args.out_status.write_text(
        f"total={total}\noutdated={outdated}\nerrors={errored}\nunknown={unknown}\nsecurity={security}\n", encoding="utf-8")
    print(f"total={total}")
    print(f"outdated={outdated}")
    print(f"errors={errored}")
    print(f"unknown={unknown}")
    print(f"security={security}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
