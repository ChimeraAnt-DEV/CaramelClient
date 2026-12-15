#!/usr/bin/env python3
"""Generates the BerryAPI script-surface table into the plan note, and checks it.

The plan note claims what the script host can do. A claim like that rots the moment the IDL
moves, so the table is generated from the vendored `tools/berry-api/berry.idl` and `--check`
fails when the committed copy differs. It also machine-checks the one claim the macros depend on:
no module in the input group can synthesise input, only observe it.

    python3 scripts/berry_surface.py --write   # regenerate the block
    python3 scripts/berry_surface.py --check   # exit 1 when the block is stale
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
IDL = ROOT / "tools" / "berry-api" / "berry.idl"
DOC = ROOT / "docs" / "agents" / "berryapi-script-modules-plan.md"
START = "<!-- berry-surface:start -->"
END = "<!-- berry-surface:end -->"

MODULE_RE = re.compile(r"^module\s+(\w+)\s*\{")
CAPABILITY_RE = re.compile(r"^  capability\s+(\w+)")
FN_RE = re.compile(r"^  fn\s+(\w+)\s*\(")
EVENT_RE = re.compile(r"^  event\s+(\w+)\s*\(")
API_VERSION_RE = re.compile(r"^api_version\s+([0-9.]+)")

# Modules whose whole job is input. A macro needs to *send* input, so these are the modules the
# potion macro and every future macro depends on, and the check below pins what they can do.
INPUT_MODULES = ("Input", "Intent", "Touch")
# The leading verb of a name that would mean "put this input into the game". Matched on the first
# token only, so a setter like `set_long_press_ms` or a read like `pointer_count` is not a hit;
# observation verbs (is_, last_, pointers) and policy reads (allowed, classify) are not in the set.
INJECTION_VERBS = ("press", "inject", "send", "dispatch", "emit", "simulate", "synth", "click")


@dataclass
class Module:
    name: str
    capability: str = "none"
    functions: list[str] = field(default_factory=list)
    events: list[str] = field(default_factory=list)


def parse(text: str) -> tuple[str, list[Module]]:
    api_version = "unknown"
    modules: list[Module] = []
    current: Module | None = None
    for line in text.splitlines():
        stripped = line.rstrip()
        if match := API_VERSION_RE.match(stripped):
            api_version = match.group(1)
        elif match := MODULE_RE.match(stripped):
            current = Module(match.group(1))
            modules.append(current)
        elif stripped == "}":
            current = None
        elif current is not None:
            if match := CAPABILITY_RE.match(stripped):
                current.capability = match.group(1)
            elif match := FN_RE.match(stripped):
                current.functions.append(match.group(1))
            elif match := EVENT_RE.match(stripped):
                current.events.append(match.group(1))
    return api_version, modules


def injection_surface(modules: list[Module]) -> list[str]:
    """Every function in the input group whose name would mean "send this input"."""
    found = []
    for module in modules:
        if module.name not in INPUT_MODULES:
            continue
        for name in module.functions:
            if name.split("_", 1)[0] in INJECTION_VERBS:
                found.append(f"{module.name}.{name}")
    return found


def render(api_version: str, modules: list[Module]) -> str:
    functions = sum(len(m.functions) for m in modules)
    events = sum(len(m.events) for m in modules)
    injection = injection_surface(modules)

    lines = [
        START,
        "",
        f"Script API **{api_version}** — {len(modules)} modules, {functions} functions, "
        f"{events} event channels, generated from `tools/berry-api/berry.idl`.",
        "",
        "| module | capability | functions | events |",
        "|---|---|---:|---:|",
    ]
    for module in modules:
        lines.append(
            f"| `{module.name}` | `{module.capability}` | {len(module.functions)} | "
            f"{len(module.events)} |"
        )
    lines.append("")
    if injection:
        lines.append(
            "Input injection: **present** — "
            + ", ".join(f"`{name}`" for name in injection)
            + ". The macro note in section 9 must be re-read before shipping."
        )
    else:
        lines.append(
            "Input injection: **absent** — no function in `Input`, `Intent` or `Touch` sends input "
            "into the game. Every macro in this client is a Java feature driving `GameBridge`, not "
            "a script (section 9)."
        )
    lines += ["", END]
    return "\n".join(lines)


def splice(doc: str, block: str) -> str:
    start = doc.find(START)
    end = doc.find(END)
    if start < 0 or end < 0:
        raise SystemExit(f"the markers are missing from {DOC}")
    return doc[:start] + block + doc[end + len(END):]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="rewrite the block in the plan note")
    parser.add_argument("--check", action="store_true", help="fail when the block is stale")
    args = parser.parse_args(argv)

    api_version, modules = parse(IDL.read_text(encoding="utf-8"))
    if not modules:
        print(f"no modules parsed from {IDL}", file=sys.stderr)
        return 1
    block = render(api_version, modules)
    doc = DOC.read_text(encoding="utf-8")
    updated = splice(doc, block)

    if args.write:
        DOC.write_text(updated, encoding="utf-8")
        print(f"wrote {len(modules)} modules to {DOC.relative_to(ROOT)}")
        return 0
    if args.check:
        if updated != doc:
            print(
                "the script-surface table is stale: run python3 scripts/berry_surface.py --write",
                file=sys.stderr,
            )
            return 1
        print(f"script surface is current: {len(modules)} modules")
        return 0
    print(block)
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
