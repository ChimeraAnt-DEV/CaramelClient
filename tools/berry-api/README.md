# The BerryAPI script IDL, vendored

`berry.idl` is a byte-for-byte copy of `api/berry.idl` from `Lynxifyy/BerryAPI`
(`main`, commit `512585a`; unchanged since `6870bd4`). It is vendored so the capability table in
`docs/agents/berryapi-script-modules-plan.md` can be regenerated and checked in CI without a
network fetch or a BerryAPI checkout.

Refresh it when the bundled `libBerryAPI.so` is rebuilt from a newer BerryAPI commit: copy the new
`api/berry.idl` here, run `python3 scripts/berry_surface.py --write`, and commit both. The IDL and
the binary are only allowed to disagree if the change is one the binary already implements — the
surface table is a claim about the binary, and `scripts/verify_berryapi_abi.py` pins the C half.
