## BerryAPI script approval gate (`core.berry` + `launcher/core/mods`)

> The verdict that put a script host in the launcher at all is in
> [berryapi-integration-sweetloader-bridge-runtime-start.md](berryapi-integration-sweetloader-bridge-runtime-start.md);
> the phase plan is in [berryapi-script-modules-plan.md](berryapi-script-modules-plan.md). This page
> covers the one question the host could not answer: **may this script run?**

BerryAPI grants a script what its manifest declares. There is no per-call permission check inside
the host, so the launcher's only lever is the directory it points the host at. The gate uses that
lever and says so, in the Scripts screen, instead of drawing a padlock over a script that would run
anyway.

### Staging: an installed script wins

`ModManager.stageBundledScript` copies `assets/berry/scripts/{manifest.json,main.luau}` into
`<instance>/berry/scripts`. `BerryScriptGate.mayReplaceStaged` decides whether it may: it copies
**only** when nothing is staged, or when the staged payload is byte-identical to the one the previous
build shipped (`shipped.sha256`, written after a copy that completed). A payload that matches neither
is someone else's script or a local edit, and an update must not delete it.

Each asset is written to `<name>.staging` and renamed into place, so a missing asset in the APK
leaves the installed file alone instead of truncating it, and `shipped.sha256` is only recorded when
both files copied. Recording a half-copied payload would license the next update to overwrite an
edit.

### The decision

`BerryScriptGate.enforce(dir, devMode, approved)` runs before `BERRY_InjectWithConfig`, so a refusal
is already in effect when the host opens the directory. Order:

1. **No manifest** → allowed; the host's own "no script" path is more accurate than a refusal.
2. **Unparseable manifest** → allowed; the loader's error names the real problem.
3. **First party** (staged payload hash == `shipped.sha256`) → allowed without a prompt.
4. **Debug build** → allowed, with a reason that says a debuggable loader skips the signature and
   cannot be a boundary. Release builds enforce.
5. Otherwise every declared capability must be approved for this `(name, payloadId)` pair, where
   `payloadId` is `source_sha256` when the manifest carries one and the staged payload's SHA-256
   otherwise. Editing the entry changes the hash, so an approval never survives an edit.
6. A capability the policy does not know is refused even if it was "approved".

A refusal moves `manifest.json`, the entry and `refusal.txt` into `berry/scripts/refused/<stamp>/`;
the loader then finds no script. Nothing is deleted, and the refusal is reversible:
`BerryScriptGate.peek` falls back to the newest `refused/<stamp>/` so the screen can still name the
script and offer its capabilities, and `restoreApproved` moves the payload back once every capability
is approved — from `ModManager` before `enforce`, and from the screen's **Approve** action so the
script is back before the next launch. Restore never overwrites a manifest that is staged again.

`isFirstParty` requires both hashes to be present. With nothing staged and no marker the two hashes
are both empty, and the naive `equals` called every stranger's script the client's own.

`BerryCapabilityPolicy` owns the kinds (`network`, `render`, `fileio`, `world`, `combat`, `input`,
`hud`, `perf`, `events`, `audio`, `cosmetic`, `packets`), the `kind:scope` split (`network:example.com`
→ kind `network`, scope `example.com`) and the one-line descriptions the screen shows.
`BerryScriptApproval` stores approvals in `SharedPreferences` under
`berry.approved.<name>.<payloadId>` as a sorted `,`-joined set.

### The Scripts screen

`BerryScriptsActivity` renders the declared capabilities with a tick or a bullet, the policy's
reason, the last refusal when there is one, and two actions: **Approve all requested (N)** and
**Revoke approval**. First-party scripts show no buttons because there is nothing to decide.

### What is verified

`BerryScriptGateTest` (20 cases, plain JUnit on a temp directory) covers the refusal, the capability
named in the refusal, approval letting the script run, an edit invalidating an approval, the
first-party fast path, an unknown capability, the debug-build notice, the scope split, the two
"leave it to the loader" paths, and the four staging cases (fresh directory, untouched copy from an
older build, edited copy, dropped-in script with no marker), and the refusal round trip (a refused
script stays visible, approving it restores it, a partial approval restores nothing, a script staged
since is never overwritten, and an empty directory is not first party).

The screen was exercised on an x86_64 API 35 emulator (`-PuiOnly` build) with a third-party manifest
staged in the app's own `files/` directory: the capability list rendered, **Approve all requested
(3)** wrote `caramel_berry_approvals.xml` keyed by the payload hash, and editing `main.luau` on the
device made **Refresh** show "Not approved yet" again. The activity stays `exported="false"` in the
shipped manifest; the on-device run used a temporary export that was reverted before the build that
was installed last.
