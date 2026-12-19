#!/usr/bin/env python3
"""Tests for scripts/berry_script_manifest.py.

The check exists because editing `main.luau` without re-signing turns scripting
off on the device with no build error. Its jobs are pinned here against the
script that actually ships: it must accept the bundled pair, reject an edit the
manifest no longer describes, and reject a capability or API version the bundle
cannot satisfy.
"""

import json
import shutil
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import berry_script_manifest as m


def run_tests() -> int:
    assert m.check() == [], "the bundled script must verify against the shipped anchor"

    with tempfile.TemporaryDirectory() as tmp:
        # 1. An edit that was not re-signed is the regression this check catches.
        copy = Path(tmp) / "edited"
        shutil.copytree(m.DEFAULT_DIR, copy)
        with open(copy / "main.luau", "a", encoding="utf-8") as fh:
            fh.write("\n-- edited without re-signing\n")
        problems = m.check(str(copy), m.DEFAULT_PUB)
        assert any("source_sha256" in p for p in problems), problems

        # 2. A capability the IDL does not declare cannot be granted.
        caps_dir = Path(tmp) / "caps"
        shutil.copytree(m.DEFAULT_DIR, caps_dir)
        manifest = json.loads((caps_dir / "manifest.json").read_text())
        manifest["capabilities"] = manifest["capabilities"] + ["telepathy"]
        (caps_dir / "manifest.json").write_text(json.dumps(manifest))
        problems = m.check(str(caps_dir), m.DEFAULT_PUB)
        assert any("unknown capabilities" in p for p in problems), problems

        # 3. An api_version the bundle cannot satisfy is refused.
        api_dir = Path(tmp) / "api"
        shutil.copytree(m.DEFAULT_DIR, api_dir)
        manifest = json.loads((api_dir / "manifest.json").read_text())
        manifest["api_version"] = "9.0.0"
        (api_dir / "manifest.json").write_text(json.dumps(manifest))
        problems = m.check(str(api_dir), m.DEFAULT_PUB)
        assert any("script API" in p for p in problems), problems

    print("berry script manifest: bundled pair verifies; edits, unknown capabilities and "
          "future API versions are refused")
    return 0


if __name__ == "__main__":
    sys.exit(run_tests())
