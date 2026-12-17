## Replay: in-game control and the `/replay` command

The recorder (`core/replay`'s native half, `pl::replay`) already captured packets on a world join
when the launcher's auto-record switch was on. That switch was the only way to start one, and the
in-game Replay tab was gated with "the replay engine is being finished" — a player could not start a
recording mid-match and could not see what had been written.

### What the tab does now

`MenuRender.cpp`'s `ReplayTab` reads `pl::replay::ReadReplayRuntimeStatus()` once per frame and shows
the recorder's own state: `idle`/`recording`/`failed`, the packets and bytes captured so far, the
last file written, the recordings folder, and the finished files (`ListReplayRecordings`, a
directory scan refreshed at most every 1.5 s). The Start/Stop button calls
`pl::replay::RunReplayCommand`, the same entry point a chat command uses, so the two cannot disagree
about what "start" means. Nothing in the tab is a cached copy of recorder state: the recorder lives
for the whole game session and a cached value could disagree with the file being written.

### Why the work is queued

`RunReplayCommand` never starts or stops the recorder on the calling thread. Installing or removing
the packet detour runs a signature scan, and removing it from the render thread would race the
capture the detour is still writing into. The request is an atomic flag consumed by the pump thread
(`ReplayRuntime.cpp`), which is also where the world-join/leave machine runs. The answer to a
`start`/`stop` therefore arrives as `ReplayRuntimeStatus::reply`, with `replySeq` so a reader shows it
once (the tab turns it into a toast). `status`, `list` and the usage line are answered immediately.

`ReplaySession` gained `StartNow`/`StopNow` for this: the constructor flag is now **auto-start on
join** (the launcher's switch), not "the recorder may run". A manual recording still ends when the
player leaves the world, because leaving is what flushes the file.

### `/replay start|stop|status|list`

`ReplayCommand.cpp` is a pure parser, host-tested (`tests/cosmetics/ReplayCommandTest.cpp`): only a
line whose command word is exactly `replay` is ours, so `/replaytime` and `/time` are forwarded.
`ReplayCommandHook.cpp` detours `LoopbackPacketSender::sendToServer`, reads the `CommandRequestPacket`
(id 77 in the generated table), takes the command string from the packet's own serialized bytes
(the first length-prefixed string — no member offset, so a layout change does not break it) and drops
the packet after answering. The server never sees `/replay`, which is what makes it work on Realms,
a private world and someone else's server.

**The command is plumbed but inactive on 1.26.60.04.** `sendToServer` has no exported symbol, so the
hook resolves it from `sigs.sendToServerSig` in the build's rules. That pattern does not exist for
this build yet (the offsets archive names no `LoopbackPacketSender` slot), and the hook refuses to
guess: it reports `the build's signature rules have no sendToServer pattern` in logcat and installs
nothing. Add a verified pattern to the `1.26.60.04` rule to turn the command on; `isExecutableAddress`
is checked first, and a pattern that does not match leaves `/replay` unavailable instead of detouring
a random function.

### Still missing (do not claim these)

- **Chat-visible replies.** The answer goes to the runtime status and logcat, not into Minecraft's
  chat: showing it there needs a locally constructed `TextPacket` dispatched through the client's
  handler, which needs `MinecraftPacketsCreatePacket` and a packet constructor. The tab's toast is
  the only in-game confirmation today.
- **A button in Minecraft's own screens.** BedrockReplay adds one with a JSON UI resource pack that
  inserts a control into `start_screen.json` (`button.replay_open_library`) and handles the press in
  `ScreenControllerHandleEvent`. That seam is not resolved here, so the entry point is the client's
  Mod Menu, not the vanilla start screen.
- **Playback.** The recorder writes `.crpl` files; nothing plays them back yet. See
  [game-replay-packet-architecture.md](game-replay-packet-architecture.md) for R2 onward.
- **Device verification.** The arm64 build is clean and the host tests cover the parser and the
  session transitions. On a cloud phone (Mobilebox, `caramel-replay`, Android 14) the debug APK
  installs, the launcher boots and `LauncherApplication.runDeferredStartup` completes; the JNI
  "no implementation found" lines for `PreloaderInput`/`BerryApi` in that log are the launcher
  calling into the game library before a game session exists, and they are caught, not fatal. The
  replay path itself is **not** proven on hardware: `StartReplayRuntime` only runs when a Minecraft
  session starts, and that phone has no Bedrock import. Re-verify the tab and the hook's log line
  the next time a real 1.26.60.4 instance is launched on a phone.

### Why the tab still looked disabled (2026-12-17)

The tab bar drew REPLAY and `ReplayTab` was complete, but `RenderMenu`'s switch had
`case MenuTab::Replay: s.tab = MenuTab::Mods;` — a leftover from when the tab was a notice — so any
press on REPLAY was rewritten to MODS in the same frame and the tab could never be shown. The
controller shoulder cycle skipped Replay for the same reason. Both are gone: Replay is an ordinary
tab in the switch and in `VisibleTabs`. The runtime also ships in **both** loaders now
(`rustyloader` got the same `src/pl/replay` tree, `sendToServerSig` in `GameHookRules`, and
`pl::memory::resolveVtable` for the codec's hand-written stream vptr); before, only an install on
the sweetloader had a recorder at all.

### Panel placement (2026-12-17)

The menu centred itself in whatever GL viewport the engine left set at present time. In a world that
is not always the whole screen (an inset or scaled UI/world pass), so the panel opened off the middle
— the "menu ends up somewhere else" report. The menu frame now draws into the largest rect the
process has ever drawn to (the surface), sets that viewport, disables a leftover scissor, and the
present hook's existing `SaveState`/`RestoreState` puts the engine's viewport and scissor back.
`SetOpen(true)` also clears the drag offset so every open starts centred, and a display smaller than
the 1040x580 panel clamps to the top-left instead of going negative.
