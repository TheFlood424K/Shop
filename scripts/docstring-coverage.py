#!/usr/bin/env python3
"""Measure Javadoc coverage over Java sources.

Dependency-free heuristic: a small state machine masks strings, chars, text
blocks and comments, then every type/method/constructor declaration is counted
as documented when a Javadoc block ends immediately above it (blank lines and
annotations in between are tolerated).

Output: key=value summary lines on stdout and, with --missing, one
``path:line: kind name`` entry per undocumented symbol.
"""
from __future__ import annotations

import argparse
import pathlib
import re
import sys

MODIFIERS = {
    "public", "protected", "private", "static", "final", "abstract",
    "synchronized", "native", "default", "strictfp",
}
PRIMITIVES = {"void", "int", "long", "double", "float", "boolean", "char", "byte", "short"}
CONTROL_KEYWORDS = {
    "if", "for", "while", "switch", "catch", "do", "else", "try", "return",
    "new", "throw", "assert", "case", "finally", "synchronized",
}
TYPE_DECL = re.compile(r"\b(class|interface|enum|record)\s+([A-Za-z_$][\w$]*)")
TOKEN_RE = re.compile(r"[A-Za-z_$][\w$]*(?:\[\])*")
ANNOTATION_PREFIX = re.compile(r"^\s*(?:@[\w$.]+(?:\((?:[^()]|\([^()]*\))*\))?\s*)+")


def mask_source(text: str):
    """Mask non-code text, keeping block-comment delimiters and line structure."""
    out = []
    javadoc_ends = set()
    state = "code"
    i = 0
    n = len(text)
    line_no = 0
    while i < n:
        c = text[i]
        if c == "\n":
            out.append("\n")
            line_no += 1
            if state == "line_comment":
                state = "code"
            i += 1
            continue
        if state == "code":
            if text.startswith("//", i):
                state = "line_comment"
                i += 2
                out.append("  ")
                continue
            if text.startswith("/*", i):
                javadoc = text.startswith("/**", i) and text[i + 3: i + 4] != "/"
                state = "javadoc" if javadoc else "block"
                out.append("/*")
                i += 2
                continue
            if text.startswith('"""', i):
                state = "textblock"
                i += 3
                out.append("   ")
                continue
            if c == '"':
                state = "string"
                i += 1
                out.append(" ")
                continue
            if c == "'":
                state = "char"
                i += 1
                out.append(" ")
                continue
            out.append(c)
            i += 1
            continue
        if state in ("string", "char"):
            quote = '"' if state == "string" else "'"
            if c == "\\":
                out.append("  ")
                i += 2
                continue
            out.append(" ")
            if c == quote:
                state = "code"
            i += 1
            continue
        if state in ("block", "javadoc"):
            if text.startswith("*/", i):
                if state == "javadoc":
                    javadoc_ends.add(line_no)
                out.append("*/")
                state = "code"
                i += 2
                continue
            out.append(" ")
            i += 1
            continue
        if state == "textblock":
            if text.startswith('"""', i):
                state = "code"
                i += 3
                out.append("   ")
                continue
            out.append(" ")
            i += 1
            continue
        # line_comment
        out.append(" ")
        i += 1
    return "".join(out).split("\n"), javadoc_ends


def _valid_prefix(before: str) -> bool:
    """True when the text before ``name(`` looks like modifiers + return type."""
    if re.search(r"[{};()=.@]", before):
        return False
    b = before
    while "<" in b:
        nb = re.sub(r"<[^<>]*>", " ", b)
        if nb == b:
            return False
        b = nb
    if "<" in b or ">" in b or "." in b:
        return False
    tokens = b.split()
    if not tokens:
        return False
    for tok in tokens:
        if tok in MODIFIERS or tok in PRIMITIVES or tok in (",", "?", "&", "extends", "super"):
            continue
        if TOKEN_RE.fullmatch(tok):
            continue
        return False
    return True


def _method_decl(code: str):
    if "=" in code:
        return None
    paren = code.find("(")
    if paren <= 0:
        return None
    prefix = code[:paren]
    name_m = re.search(r"([A-Za-z_$][\w$]*)\s*$", prefix)
    if not name_m:
        return None
    name = name_m.group(1)
    if name in CONTROL_KEYWORDS:
        return None
    before = prefix[: name_m.start()].strip()
    if not before or not _valid_prefix(before):
        return None
    return name


def find_symbols(masked_lines):
    """Yield (line_index, kind, name) for every type/method/constructor decl."""
    symbols = []
    for idx, raw in enumerate(masked_lines):
        stripped = raw.strip()
        if not stripped or stripped.startswith("@"):
            continue
        code = ANNOTATION_PREFIX.sub("", raw).strip()
        if not code:
            continue
        t = TYPE_DECL.search(code)
        if t:
            symbols.append((idx, t.group(1), t.group(2)))
            continue
        name = _method_decl(code)
        if name:
            symbols.append((idx, "method", name))
    return symbols


def is_documented(idx: int, masked_lines, javadoc_ends) -> bool:
    if idx in javadoc_ends:
        return True
    j = idx - 1
    while j >= 0:
        s = masked_lines[j].strip()
        if not s or s.startswith("@"):
            j -= 1
            continue
        break
    return j in javadoc_ends


def measure(root: pathlib.Path):
    documented = 0
    total = 0
    missing = []
    for path in sorted(root.rglob("*.java")):
        text = path.read_text(encoding="utf-8", errors="replace")
        masked_lines, javadoc_ends = mask_source(text)
        for idx, kind, name in find_symbols(masked_lines):
            total += 1
            if is_documented(idx, masked_lines, javadoc_ends):
                documented += 1
            else:
                missing.append(f"{path.as_posix()}:{idx + 1}: {kind} {name}")
    return documented, total, missing


def main(argv=None):
    parser = argparse.ArgumentParser(description="Measure Javadoc coverage.")
    parser.add_argument("roots", nargs="+", type=pathlib.Path, help="Java source roots")
    parser.add_argument("--missing", type=pathlib.Path, default=None,
                        help="Write undocumented symbols to this file")
    parser.add_argument("--limit", type=int, default=60,
                        help="Max entries written to the missing file (0 = all)")
    args = parser.parse_args(argv)

    documented = 0
    total = 0
    missing = []
    for root in args.roots:
        if not root.exists():
            print(f"error: source root does not exist: {root}", file=sys.stderr)
            return 2
        d, t, m = measure(root)
        documented += d
        total += t
        missing.extend(m)

    percent = (documented * 100.0 / total) if total else 100.0
    print(f"percent={percent:.1f}")
    print(f"documented={documented}")
    print(f"total={total}")
    if args.missing is not None:
        limit = len(missing) if args.limit <= 0 else min(args.limit, len(missing))
        args.missing.write_text("\n".join(missing[:limit]) + ("\n" if limit else ""), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
