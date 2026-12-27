# The Xbox friends list (the card and modal that never showed a friend)

## Symptom

The Friends card on Home always drew its empty state, and the Friends modal listed the empty-state
sentence as a row. Neither ever showed a real Xbox Live friend.

## Cause

The whole read path already existed and was unit-tested — `XboxPeopleHub` parses
`/users/xuid({xuid})/people` and `XboxFriendsClient` fetches it with the account's own
`http://xboxlive.com` XSTS token (which the Bedrock chain already mints, so no extra consent). What
was missing was the wiring: nothing called `XboxFriendsClient.fetch`, `CaramelLauncherState` had no
friends field, and both screens hard-coded their empty states.

## Fix

- `CaramelLauncherState.friends` (list) and `friendsStatus` (a "loading" line, an error reason, or
  empty when loaded) carry the data.
- `MainActivity.loadFriends()` mints the XSTS token off the UI thread (`MsftAuthManager.xboxLiveXsts`)
  and fetches through `XboxFriendsClient`; `refreshState()` triggers it once per signed-in account id,
  so a recompose or a tab switch does not refetch. A missing token or a PeopleHub error becomes a
  status line, never an empty list with no explanation. `onDestroy` closes the client.
- `CaramelFriendRow` (the real picture, gamertag, presence) is drawn by the Home card (up to four)
  and by the modal's searchable `LazyColumn`. The modal filters on the gamertag and shows a distinct
  "no matching friends" empty state when a search excludes everything.

## Do not regress

- `FriendsListWiringTest` pins that the activity calls the client with the account's XSTS token and
  that both screens render `CaramelFriendRow`; it also pins that the modal no longer draws the
  empty-state body as a list item.
- The friends fetch must stay off the UI thread and must not be retriggered on every recompose.

## Requests (the "requests never show" bug)

Xbox Live keeps no friend-request object: a follow that is not returned **is** the request. The
launcher read only `/users/xuid({xuid})/people`, which is the accounts the caller follows, so:

- a request the caller **sent** was in the list but drew exactly like a friend (`Offline`), and
- a request the caller **received** was not in the list at all, because that person does not appear
  in the caller's own follows.

Fix, all unit-tested without a device:

- `XboxPeopleHub.parsePeople` keeps `isFollowingCaller` / `isFollowedByCaller`.
- `XboxPeopleHub.followersUrl` reads `/people/followers` (the accounts that follow the caller).
- `XboxPeopleHub.classify(following, followers, followersKnown)` splits the union into `friends`,
  `incoming`, `outgoing`. When the follow read failed it reports `followersKnown == false` and
  claims nothing: with per-entry flags it can still mark a sent request, and with no evidence at all
  the row stays a friend rather than inventing a request.
- `XboxFriendsClient.fetchGraph` does both reads on its own executor; `fetch` (single read) is kept
  for callers that only want the follow list.
- `CaramelFriendInfo.relation` (`CaramelFriendRelation`) is drawn by `CaramelFriendRow` as
  "Friend request received" / "Request sent" instead of a presence line, and `MainActivity` puts
  the received requests first so they are not below the fold.

Not verified on a device: that `/people/followers` is served for a Bedrock account's XSTS token.
The code degrades to the plain friend list with the error line when it is not, which is the old
behaviour, so a wrong path costs the request labels and nothing else.

## The list that still never loaded (wrong PeopleHub route, and the Java endpoint)

Even wired up, the card sat on "Friends did not load. Try again." and no friend ever wore the
Caramel chip. Five separate faults, each now pinned by a test:

- **The PeopleHub URL shape was wrong.** `friendsUrl`/`followersUrl` built
  `/users/xuid({xuid})/people?decoration=preferredColor,presenceDetail&maxItems=…`. PeopleHub reads
  decorations as **path segments on the social routes** and serves no query on them, so that shape
  is rejected or answered without names and presence. They now build
  `/users/me/people/social/decoration/preferredColor,detail,presenceDetail` and
  `/users/me/people/followers/decoration/preferredColor,detail,presenceDetail`. The account is `me`
  because the XSTS token already names it, so the `xuid`/`maxItems` parameters were dropped rather
  than left looking load-bearing. Requests also send `Accept-Language`, so presence comes back in
  the player's language.
- **`api.minecraftservices.com/friends` ran first.** That read needs a Minecraft Services bearer
  (a Bedrock-to-Java token exchange a Bedrock-only account cannot complete) and it answers with
  Minecraft **profile UUIDs** where everything downstream — the request split, `CaramelUserRegistry`,
  `CaramelIdentity`, the badge — is keyed on Xbox **XUIDs**. `MainActivity.fetchFriends` now reads
  PeopleHub directly; `XboxFriendsClient.fetchMinecraftServices` is kept and documented as *not* on
  this path, because its ids can never match a friend row.
- **A 404 was read as "no friends".** `XboxFriendsClient.read` turned every 404 into an empty list,
  which is how a wrong route looked like an empty social graph. A 404 is now an error carrying the
  route (query stripped) and a bounded body snippet, so a bug report shows what Xbox said.
- **`friendsErrorText` did not recognise the client's own wording.** It matched `connect`/`network`
  but not `Could not reach Xbox Live.`, so an offline read collapsed into the generic "Try again"
  line. It now maps `could not reach` to the offline string and `not signed in` to the sign-in one.
- **A follower-only failure blanked the card.** `fetchGraph` returns the friend list *plus* an error
  when only `/people/followers` failed; `applyFriendsGraph` now fails the card only when nothing at
  all came back (`failed = error != null && !hasAny`, where `XboxPeopleHub.anyRelationship` is true
  for a friend *or* a received *or* a sent request), and logs the follower failure instead of
  drawing it. Counting only mutual friends failed the card while it was drawing request rows: an
  account whose only relationships are pending requests saw the error line over a populated list.
  Losing the request labels must not lose the friends.

### Decorations and contract version (what the string was checked against)

The route shape is pinned by the tests; the decoration names and the contract version were checked
against clients that read the same endpoints in production:

| source | request |
| --- | --- |
| `LucienHH/bedrock-portal` (Bedrock) | `/users/me/people/social/decoration/detail,preferredColor,follower` and `/users/me/people/followers/decoration/…`, `x-xbl-contract-version: 5` |
| `xcclycs/PCL-X` (Minecraft launcher) | first candidate `…/people/social/decoration/preferredColor,detail,multiplayerSummary,presenceDetail` @5, fallbacks dropping decorations before dropping to @3 |
| `JordanWebDev/xcloud`, `iegoff/greenlight-rs`, `MondoBoricua/mt3k-launcher` | `…/people/social/decoration/preferredcolor,detail,multiplayersummary,presencedetail` @3 |

- **Casing:** tokens are matched case-insensitively. `bedrock-portal` sends
  `decoration/detail,preferredcolor` for a single profile and `decoration/detail,preferredColor,…`
  for the social routes in the same file, and both are served. The camelCase spelling is kept
  because it is the spelling PCL-X's first two candidates use, and it matches the JSON field names.
- **`detail` is required for the rows this screen draws.** It is what adds `displayPicRaw` and
  `realName`, which `parsePeople` reads; without it an avatar is blank. Every reference client that
  draws pictures asks for it. `preferredColor` adds the profile colour and `presenceDetail` the
  presence line.
- **Contract version stays 5.** Both `bedrock-portal` and `PCL-X` read these two routes at 5 with
  this decoration set; 3 is only their fallback for a server that rejects the newer decorations.

### The Caramel badge: wire evidence, plus a published list

The chip beside a name is a claim about another person ("this account runs CaramelClient"), so the
rule has to be evidence. It used to be *only* wire evidence — an account seen on a Caramel-only
protocol (voice or cosmetic sync) — which meant the badge never lit for a friend who plays Caramel in
another world. That is half of what the friends screen is for.

- **`CaramelUserRegistry`** reads `resources/launcher/caramel_users.json`
  (`{"schemaVersion":1,"xuids":[...]}`, or a bare array) at startup, caches it, and keeps the cached
  copy when a fetch fails, so an outage cannot silently turn every badge off. Only string entries are
  ids; a number or a nested object that snuck into the list is dropped rather than compared.
- **`CaramelUserDirectory.isCaramelUser(context, xuid)`** is wire evidence ∪ published list, and the
  two call sites (`addFriendRows`, friend search) ask with a context. `isCaramelUser(xuid, heard,
  published)` is the pure rule the tests pin. A blank id never matches, whatever either set contains.
- **Publishing is an operator action.** Nothing in the client adds an id to that list: an id belongs
  there only with its owner's consent. The wire evidence still covers anyone this device has actually
  met, so the list can stay small.
- Tests: `CaramelUserRegistryTest` (both document shapes, normalisation, junk entries, malformed
  document) and the extended `CaramelUserDirectoryTest` (published id earns the badge, unknown and
  blank ids do not).

### What is still missing for the badge

The badge rule is correct and now has real XUIDs to compare against, but
`resources/launcher/caramel_users.json` holds `"xuids": []`, so the only badge source in practice is
wire evidence (voice or cosmetic sync) — a friend you have never stood next to in a world is still
unbadged. Two things changed to make the published list usable when it is populated:

- `CaramelUserRegistry.ids` falls back to the copy **shipped in the APK** (`assets/launcher/…`,
  because `resources/` is an assets root) when no fetch has landed yet, so a first run that is
  offline or has GitHub blocked can still badge a published id.
- That asset has exactly **one** copy, `resources/launcher/caramel_users.json`: `resources/` is an
  assets source root, so a Gradle copy into `app/src/main/assets` would package the same path twice
  and fail `mergeDebugAssets` with "Duplicate resources" (the changelog feed hit that). The
  `verifyFriendsRegistryAsset` task, wired into `preBuild`, fails the build if the file is missing,
  if a second copy reappears under `src/main/assets/launcher/`, or if it is no longer a
  `{"schemaVersion":1,"xuids":[…]}` object.
- A friend row now carries a real Xbox XUID, so an id added to that file actually matches.

Populating it stays an operator action — an id goes in only with its owner's consent. The real fix
(and what is still open) is a small opt-in presence endpoint that registers a signed-in account's
XUID, with an opt-out toggle, and is queried in batches for the loaded friends.
