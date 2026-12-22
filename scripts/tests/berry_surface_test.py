#!/usr/bin/env python3
"""Tests for scripts/berry_surface.py.

Two jobs are pinned here: the committed table matches the vendored IDL, and the input-injection
claim is decided by the parse rather than by the prose. The second one is the reason the tool exists
— section 9 of the plan note says macros cannot be scripts, and that statement has to break the
build the day the IDL grows a press.
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import berry_surface as b


def run_tests() -> int:
    api_version, modules = b.parse(b.IDL.read_text(encoding="utf-8"))
    assert api_version == "1.1.0", f"unexpected script API version: {api_version}"
    assert len(modules) == 35, f"expected 35 modules, parsed {len(modules)}"
    assert sum(len(m.functions) for m in modules) == 506, "function count drifted from the IDL"

    names = {m.name for m in modules}
    for expected in ("Input", "Intent", "Touch", "Hud", "Packets", "Mod"):
        assert expected in names, f"module {expected} missing from the parse"

    # The parse must not leak a function into the module that follows it.
    input_module = next(m for m in modules if m.name == "Input")
    assert "is_key_down" in input_module.functions, "Input.is_key_down not attributed to Input"
    assert not any(fn.startswith("list") for fn in input_module.functions), \
        "Input picked up a function from the next module"

    # No input module can send input: this is the claim section 2.2 and 9 rest on.
    assert b.injection_surface(modules) == [], \
        "an input module grew a send function; update section 9 of the plan note"

    # A setter that merely contains "press" is not an injection function.
    probe = [b.Module("Touch", "input", ["set_long_press_ms", "pointer_count"])]
    assert b.injection_surface(probe) == [], "the verb check must match the leading token only"
    planted = [b.Module("Touch", "input", ["press_at"])]
    assert b.injection_surface(planted) == ["Touch.press_at"], "a real press must be detected"

    # The committed block is current.
    block = b.render(api_version, modules)
    doc = b.DOC.read_text(encoding="utf-8")
    assert b.splice(doc, block) == doc, \
        "the committed table is stale: run python3 scripts/berry_surface.py --write"

    print(f"berry surface: {len(modules)} modules, injection absent, table current")
    return 0


if __name__ == "__main__":
    raise SystemExit(run_tests())
