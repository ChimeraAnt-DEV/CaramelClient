#!/usr/bin/env python3
"""Check that a bundled script still matches its manifest and the shipped anchor.

The loader refuses a script whose `source_sha256` or signature no longer matches
its source, so editing `main.luau` without re-signing turns the feature off on
the device with no build error. This check is the build-time half: it verifies
the manifest against `res/raw/berry_script_pubkey.txt` with the same Ed25519 and
the same canonical payload `tools/berry-sign.py` writes.

    python3 scripts/berry_script_manifest.py
    python3 scripts/berry_script_manifest.py --dir app/src/main/assets/berry/scripts
"""

from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_DIR = os.path.join(ROOT, "app", "src", "main", "assets", "berry", "scripts")
DEFAULT_PUB = os.path.join(ROOT, "app", "src", "main", "res", "raw", "berry_script_pubkey.txt")
IDL = os.path.join(ROOT, "tools", "berry-api", "berry.idl")

REQUIRED_FIELDS = ("name", "version", "author", "entry", "capabilities", "signature")


def _signer():
    path = os.path.join(ROOT, "tools", "berry-sign.py")
    spec = importlib.util.spec_from_file_location("berry_sign", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _idl_surface():
    """The capability set and API version the vendored IDL declares."""
    caps, api_version = set(), None
    for line in open(IDL, encoding="utf-8"):
        if line.startswith("api_version"):
            api_version = line.split()[1]
        m = re.match(r"\s*capability\s+(\w+)", line)
        if m:
            caps.add(m.group(1))
    return caps, api_version


def _version_tuple(text: str) -> tuple:
    return tuple(int(p) for p in re.findall(r"\d+", text)[:3])


def check(script_dir: str = DEFAULT_DIR, pub_path: str = DEFAULT_PUB) -> list[str]:
    problems: list[str] = []
    manifest_path = os.path.join(script_dir, "manifest.json")
    if not os.path.isfile(manifest_path):
        return [f"no manifest at {manifest_path}"]

    manifest = json.load(open(manifest_path, encoding="utf-8"))
    for field in REQUIRED_FIELDS:
        if field not in manifest:
            problems.append(f"manifest is missing `{field}`")
    if problems:
        return problems

    entry = os.path.join(script_dir, manifest["entry"])
    if not os.path.isfile(entry):
        return [f"entry `{manifest['entry']}` does not exist in {script_dir}"]

    # 1. The source hash must describe the file that ships, not the one that was signed.
    actual = hashlib.sha256(open(entry, "rb").read()).hexdigest()
    if manifest.get("source_sha256") != actual:
        problems.append(
            "source_sha256 does not match the entry file "
            f"({manifest.get('source_sha256')} != {actual}); re-sign with tools/berry-sign.py"
        )

    # 2. The declared capability set must exist, and the API requirement must be met.
    caps, api_version = _idl_surface()
    unknown = [c for c in manifest["capabilities"] if c.split(":", 1)[0] not in caps]
    if unknown:
        problems.append(f"manifest declares unknown capabilities: {sorted(unknown)}")
        return problems
    # 3. The signature must verify against the key the app ships.
    anchor = open(pub_path, encoding="utf-8").read().strip()
    signer = _signer()
    try:
        signature = bytes.fromhex(manifest["signature"])
        public_key = bytes.fromhex(anchor)
        # The signature is over the 32-byte payload digest, not the payload text.
        digest = signer.payload_hash(manifest)
    except ValueError as exc:
        return problems + [f"manifest field rejected: {exc}"]
    if not signer.verify(signature, bytes.fromhex(digest), public_key):
        problems.append("signature does not verify against res/raw/berry_script_pubkey.txt")
    if manifest.get("payload_hash") and manifest["payload_hash"] != digest:
        problems.append("payload_hash does not match the canonical payload")

    declared = manifest.get("api_version")
    if declared and api_version and _version_tuple(declared) > _version_tuple(api_version):
        problems.append(f"manifest requires script API {declared}, the bundle implements {api_version}")

    return problems


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=DEFAULT_DIR)
    ap.add_argument("--pub", default=DEFAULT_PUB)
    args = ap.parse_args()

    problems = check(args.dir, args.pub)
    if problems:
        for p in problems:
            print(f"berry script manifest: {p}")
        return 1
    print(f"berry script manifest: OK ({os.path.basename(args.dir)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
