#!/usr/bin/env python3
"""Probe what the BerryAPI script surface actually answers.

The vendored IDL (`tools/berry-api/berry.idl`) is a claim about the binary. This
script turns that claim into a measurement: it generates a Luau script that, for
every declared `fn`, reports whether the binding is registered, and for the
read-only ones calls it and records what came back.

Three answers matter and they are different:

  missing    the IDL declares it, the VM has no such function (drift)
  unavailable the binding is registered but the service is not bound in this host
  answered   the call returned without raising

Mutating functions are only checked for registration: the probe must be safe to
run on a developer machine, so it never writes a file, opens a socket or sends
input.

Usage:
    python3 scripts/berry_capability_probe.py --berry-run /tmp/berryapi-src/build/berry-run
    python3 scripts/berry_capability_probe.py --write      # refresh the checked-in report
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IDL = os.path.join(ROOT, "tools", "berry-api", "berry.idl")
REPORT = os.path.join(ROOT, "docs", "BERRYAPI_CAPABILITY_PROBE.md")

# Calling anything here would write, connect or inject; registration only.
SIDE_EFFECTING_PREFIXES = (
    "set_", "create_", "add_", "remove_", "delete_", "clear_", "reset_", "start_", "stop_",
    "send_", "write_", "open_", "close_", "load_", "save_", "install_", "uninstall_", "equip_",
    "play_", "connect_", "request_", "register_", "toggle_", "show_", "hide_", "attach_",
    "detach_", "run_", "exec_", "eval_", "compile_", "upload_", "download_", "post_", "publish_",
    "emit_", "fire_", "trigger_", "enable_", "disable_", "update_", "apply_", "commit_",
    "flush_", "cancel_", "pause_", "resume_", "seek_", "step_", "jump_", "teleport_", "give_",
    "take_", "drop_", "use_", "press_", "release_", "click_", "tap_", "swipe_", "move_", "drag_",
    "pinch_", "rotate_", "zoom_", "draw_", "push_", "pop_", "bind_", "unbind_", "watch_",
    "spawn_", "destroy_", "kick_", "ban_", "mute_", "unmute_", "join_", "leave_", "begin_",
    "end_", "frame_", "tick_", "tween_", "blend_", "cross_", "fade_", "sweep_", "emit",
)

# Modules whose calls reach the network, the microphone or the game's own state.
SIDE_EFFECTING_MODULES = {
    "Network", "Ws", "JsonRpc", "Voice", "Audio", "Package", "Shader", "Touch", "Radial",
    "Ui", "Animator", "Record", "ReplayMod", "Replay", "Fs",
}

TYPE_LITERALS = {
    "number": "1",
    "bool": "true",
    "string": '"x"',
    "Table": "{}",
    "Actor": "nil",
    "Vec3": "{x=0,y=0,z=0}",
    "Rgba": "{r=0,g=0,b=0,a=1}",
    "Widget": "0",
    "Task": "0",
    "HttpResult": "nil",
}

FN_RE = re.compile(r"^\s*fn\s+(\w+)\s*\(([^)]*)\)\s*->\s*(\w+)")
MODULE_RE = re.compile(r"^\s*module\s+(\w+)\s*\{")
CAP_RE = re.compile(r"^\s*capability\s+(\w+)")
EVENT_RE = re.compile(r"^\s*event\s+(\w+)\s*\(")


def parse_idl(path: str):
    api_version = None
    modules = []
    current = None
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if line.startswith("api_version"):
            api_version = line.split()[1]
            continue
        m = MODULE_RE.match(line)
        if m:
            current = {"name": m.group(1), "capability": None, "fns": [], "events": []}
            modules.append(current)
            continue
        if current is None:
            continue
        if line.strip() == "}":
            current = None
            continue
        m = CAP_RE.match(line)
        if m and current["capability"] is None:
            current["capability"] = m.group(1)
            continue
        m = EVENT_RE.match(line)
        if m:
            current["events"].append(m.group(1))
            continue
        m = FN_RE.match(line)
        if m:
            name, args, ret = m.groups()
            types = []
            for arg in args.split(","):
                arg = arg.strip()
                if not arg:
                    continue
                # `name: type`, and the IDL writes ranges as `number[0,64]`
                t = arg.split(":", 1)[1].strip() if ":" in arg else "number"
                t = re.sub(r"\[.*\]", "", t).strip()
                types.append(t)
            current["fns"].append({"name": name, "args": types, "ret": ret})
    return api_version, modules


def luau_aliases(module: str) -> list[str]:
    """The binding table exposes modules as globals; `CombatState` is `combat_state`."""
    snake = re.sub(r"(?<!^)(?=[A-Z])", "_", module).lower()
    camel = module[0].lower() + module[1:]
    out = []
    for a in (module.lower(), snake, camel):
        if a not in out:
            out.append(a)
    return out


def is_side_effecting(module: str, fn: str) -> bool:
    if module in SIDE_EFFECTING_MODULES:
        return True
    return fn.startswith(SIDE_EFFECTING_PREFIXES)


def emit_probe(api_version: str, modules) -> str:
    lines = [
        "-- Generated by scripts/berry_capability_probe.py. Do not edit.",
        "local rows = {}",
        "",
        "local function row(module, fn, state, detail)",
        "  rows[#rows + 1] = string.format('PROBE\\t%s\\t%s\\t%s\\t%s', module, fn, state, detail or '')",
        "end",
        "",
        "local function preview(v)",
        "  local t = type(v)",
        "  if t == 'table' then return 'table' end",
        "  local s = tostring(v)",
        "  s = s:gsub('^%[string \"[^\"]*\"%]:%d+: ', '')",
        "  if #s > 100 then s = string.sub(s, 1, 100) .. '...' end",
        "  return (s:gsub('[\\t\\n\\r]', ' '))",
        "end",
        "",
        "return {",
        "  on_load = function()",
    ]
    for mod in modules:
        alias = luau_aliases(mod["name"])[0]
        candidates = ", ".join(f"'{a}'" for a in luau_aliases(mod["name"]))
        lines.append(f"    -- {mod['name']} ({len(mod['fns'])} fn)")
        lines.append(f"    local {alias} = nil")
        lines.append(f"    for _, name in ipairs({{ {candidates} }}) do")
        lines.append("      if type(_G[name]) == 'table' then " + f"{alias} = _G[name] break end")
        lines.append("    end")
        lines.append(f"    if type({alias}) ~= 'table' then")
        lines.append(
            f"      for _, fn in ipairs({{ {', '.join(repr(m['name']) for m in mod['fns'])} }}) do"
            .replace("'", '"')
        )
        lines.append(f"        row('{mod['name']}', fn, 'module_missing', 'no `{alias}` table')")
        lines.append("      end")
        lines.append("    else")
        for fn in mod["fns"]:
            name = fn["name"]
            if is_side_effecting(mod["name"], name):
                lines.append(
                    f"      if type({alias}['{name}']) ~= 'function' then "
                    f"row('{mod['name']}', '{name}', 'missing', 'not registered') else "
                    f"row('{mod['name']}', '{name}', 'registered', 'not called (side effect)') end"
                )
            else:
                args = ", ".join(TYPE_LITERALS.get(t, "nil") for t in fn["args"])
                call = f"{alias}['{name}']({args})" if fn["args"] else f"{alias}['{name}']()"
                lines.append(f"      if type({alias}['{name}']) ~= 'function' then")
                lines.append(f"        row('{mod['name']}', '{name}', 'missing', 'not registered')")
                lines.append("      else")
                lines.append(f"        local ok, res = pcall(function() return {call} end)")
                lines.append("        if ok then")
                lines.append(f"          row('{mod['name']}', '{name}', 'answered', preview(res))")
                lines.append("        else")
                lines.append(
                    f"          row('{mod['name']}', '{name}', 'unavailable', preview(res))"
                )
                lines.append("        end")
                lines.append("      end")
        lines.append("    end")
    lines += [
        "    for _, r in ipairs(rows) do print(r) end",
        "    print('PROBE-END\\t' .. #rows)",
        "  end,",
        "  on_frame = function(dt) end,",
        "}",
        "",
    ]
    return "\n".join(lines)


def run_probe(berry_run: str, api_version: str, modules, caps) -> list[dict]:
    workdir = tempfile.mkdtemp(prefix="berry-probe-")
    manifest = {
        "name": "caramel-capability-probe",
        "version": "0.0.1",
        "author": "Lynxifyy",
        "entry": "main.luau",
        "capabilities": sorted(caps),
    }
    with open(os.path.join(workdir, "manifest.json"), "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, indent=2)
    with open(os.path.join(workdir, "main.luau"), "w", encoding="utf-8") as fh:
        fh.write(emit_probe(api_version, modules))

    proc = subprocess.run(
        [berry_run, "run", workdir, "--dev", "--ticks", "1", "--frames", "1"],
        capture_output=True,
        text=True,
        timeout=600,
    )
    rows = []
    for line in proc.stdout.splitlines():
        if not line.startswith("PROBE\t"):
            continue
        _, module, fn, state, detail = (line.split("\t") + ["", "", "", "", ""])[:5]
        rows.append({"module": module, "fn": fn, "state": state, "detail": detail})
    if not rows:
        sys.stderr.write(proc.stdout[-4000:])
        sys.stderr.write(proc.stderr[-4000:])
        raise SystemExit("berry-run produced no PROBE rows")
    return rows


def render_report(api_version: str, modules, rows, berry_run: str) -> str:
    by_module: dict[str, list[dict]] = {}
    for r in rows:
        by_module.setdefault(r["module"], []).append(r)

    total = len(rows)
    missing = [r for r in rows if r["state"] in ("missing", "module_missing")]
    unavailable = [r for r in rows if r["state"] == "unavailable"]
    answered = [r for r in rows if r["state"] == "answered"]

    out = [
        "# BerryAPI capability probe (generated)",
        "",
        "Generated by `scripts/berry_capability_probe.py` from the vendored IDL "
        f"(`tools/berry-api/berry.idl`, script API {api_version}) against `berry-run`.",
        "Regenerate with `python3 scripts/berry_capability_probe.py --write`.",
        "",
        "Every declared `fn` is checked for registration. Read-only functions are then called and",
        "the answer recorded; mutating ones are registration-only, because a probe must not write a",
        "file, open a socket or send input. `unavailable` means the binding exists and the host has",
        "no service behind it (no game, no seam, no GL) — it is not drift.",
        "",
        f"- declared functions: **{total}**",
        f"- answered: **{len(answered)}**",
        f"- registered but unavailable in this host: **{len(unavailable)}**",
        f"- **missing (IDL declares it, VM does not have it): {len(missing)}**",
        "",
        "| module | declared | answered | unavailable | missing |",
        "|---|---:|---:|---:|---:|",
    ]
    for mod in modules:
        rs = by_module.get(mod["name"], [])
        a = sum(1 for r in rs if r["state"] == "answered")
        u = sum(1 for r in rs if r["state"] == "unavailable")
        m = sum(1 for r in rs if r["state"] in ("missing", "module_missing"))
        flag = " **!!**" if m else ""
        out.append(f"| `{mod['name']}` | {len(rs)} | {a} | {u} | {m}{flag} |")

    if missing:
        out += ["", "## Missing bindings (drift)", ""]
        for mod in modules:
            rs = [r for r in by_module.get(mod["name"], []) if r["state"] in ("missing", "module_missing")]
            if not rs:
                continue
            out.append(f"- `{mod['name']}`: " + ", ".join(f"`{r['fn']}`" for r in rs))
            for r in rs:
                if r["detail"]:
                    out.append(f"  - `{r['fn']}` → {r['detail']}")

    if unavailable:
        out += ["", "## Registered, no service in this host", ""]
        for mod in modules:
            rs = [r for r in by_module.get(mod["name"], []) if r["state"] == "unavailable"]
            if not rs:
                continue
            out.append(f"- `{mod['name']}`: " + ", ".join(f"`{r['fn']}`" for r in rs))
            for r in rs:
                if r["detail"]:
                    out.append(f"  - `{r['fn']}` → {r['detail']}")

    out += ["", "## Answers worth reading", ""]
    for mod in modules:
        rs = [r for r in by_module.get(mod["name"], []) if r["state"] == "answered"]
        if not rs:
            continue
        out.append(f"**`{mod['name']}`**")
        out.append("")
        for r in rs:
            out.append(f"- `{r['fn']}` → `{r['detail'] or 'nil'}`")
        out.append("")
    return "\n".join(out).rstrip() + "\n"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--berry-run", default=os.environ.get("BERRY_RUN", "/tmp/berryapi-src/build/berry-run"))
    ap.add_argument("--write", action="store_true", help="write the checked-in report")
    args = ap.parse_args()

    if not os.path.exists(args.berry_run):
        raise SystemExit(f"berry-run not found at {args.berry_run} (build it with `make berry-run`)")

    api_version, modules = parse_idl(IDL)
    caps = {m["capability"] for m in modules if m["capability"]}
    rows = run_probe(args.berry_run, api_version, modules, caps)
    report = render_report(api_version, modules, rows, args.berry_run)

    missing = [r for r in rows if r["state"] in ("missing", "module_missing")]
    print(f"{len(rows)} declared functions, {len(missing)} missing, "
          f"{sum(1 for r in rows if r['state'] == 'unavailable')} unavailable, "
          f"{sum(1 for r in rows if r['state'] == 'answered')} answered")
    if missing:
        for r in missing[:40]:
            print(f"  MISSING {r['module']}.{r['fn']} ({r['detail']})")
        if len(missing) > 40:
            print(f"  ... and {len(missing) - 40} more")

    if args.write:
        with open(REPORT, "w", encoding="utf-8") as fh:
            fh.write(report)
        print(f"wrote {REPORT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
