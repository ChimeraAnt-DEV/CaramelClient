#!/usr/bin/env python3
"""Tests for the RTTI/vtable and cross-reference queries in tools/verify-binary.

The decoders are pure functions over instruction words, so they are pinned here without a
library. When ``MINECRAFT_LIB`` points at a real ``libminecraftpe.so`` the resolver is also
checked against the one vtable the repository has already documented by hand, which is what
catches a silent decoding regression.
"""

import importlib.machinery
import importlib.util
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_loader(
    "verify_binary", importlib.machinery.SourceFileLoader("verify_binary", str(ROOT / "tools" / "verify-binary")))
vb = importlib.util.module_from_spec(spec)
spec.loader.exec_module(vb)


def run_tests() -> int:
    # ADRP x8, page(0x2000) at pc 0x1000: imm = 1, immlo = 1, immhi = 0.
    assert vb.decode_adrp(0xB0000008, 0x1000) == 0x2000
    # A negative page delta walks backwards, not into a huge positive address.
    assert vb.decode_adrp(0xF0FFFFE8, 0x2000) == 0x1000
    # Non-ADRP words are refused rather than misread.
    assert vb.decode_adrp(0x91006108, 0x1000) is None

    # add x8, x8, #0x18 / ldr x8, [x8, #0x18]
    assert vb.decode_page_offset(0x91006108) == ("add", 0x18)
    assert vb.decode_page_offset(0xF9400D08) == ("ldr", 0x18)
    assert vb.decode_page_offset(0xB0000008) is None

    lib = os.environ.get("MINECRAFT_LIB")
    if lib and Path(lib).is_file():
        elf = vb.Elf(lib)
        row = vb.describe_typeinfo(elf, "LivePlayerRenderer")
        # Documented in docs/agents/native-cosmetics-seams-verified-offsets.md for 1.26.60.28.
        assert row["vtable"] == 0x15144A68, hex(row["vtable"])
        assert len(row["slots"]) == 19, len(row["slots"])
        assert row["slots"][17][1] == 0xAEAEFB4, hex(row["slots"][17][1])
        assert vb.xrefs(elf, 0x2FCA24B), "the render diagnostic must have code references"
        print("verify-binary xref: decoders pinned; LivePlayerRenderer resolves to the documented vtable")
    else:
        print("verify-binary xref: decoders pinned (set MINECRAFT_LIB to check the resolver)")
    return 0


if __name__ == "__main__":
    sys.exit(run_tests())
