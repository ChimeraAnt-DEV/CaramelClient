#!/usr/bin/env bash
# Fails if the shared in-game Mod Menu sources drift between the two preloader submodules.
#
# src/pl/menu is compiled by both SweetLoader and RustyLoader, so a fix applied to one and not the
# other silently diverges the two builds. The only permitted per-crate difference is the runtime
# logger name, which both crates now expose as `plRuntimeLogger` (see include/pl/Logger.hpp), so the
# files are expected to be byte-identical.
set -eu

root="$(cd "$(dirname "$0")/.." && pwd)"
a="$root/app/src/main/cpp/sweetloader/src/pl/menu"
b="$root/app/src/main/cpp/rustyloader/src/pl/menu"

if diff -rq "$a" "$b"; then
  echo "menu sources in sync: $a == $b"
else
  echo "menu sources DRIFTED between sweetloader and rustyloader (see files above)" >&2
  echo "copy the fixed file(s) into both submodules before committing" >&2
  exit 1
fi
