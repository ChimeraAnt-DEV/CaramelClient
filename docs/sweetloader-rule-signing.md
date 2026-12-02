# Signing the sweetloader rule file

The sweetloader's hook rules decide which code addresses in `libminecraftpe.so` get patched. They
ship as a data file (`resources/sweetloader/sweetloader_signature_rules_source.json`) rather than as
compiled-in constants, so a new Minecraft build can be supported by publishing a new rule file
instead of shipping an app update.

That makes the file remote input, and remote input that selects patch addresses is the most
dangerous kind there is. A tampered rule file could point the hooks anywhere. The file is therefore
**signed**, and the client verifies the detached signature before installing it.

## What ships

| Asset | Purpose |
| --- | --- |
| `resources/sweetloader/sweetloader_signature_rules_source.json` | The rules themselves |
| `resources/sweetloader/sweetloader_signature_rules_source.json.sig` | Detached base64 signature over the exact bytes of the rule file |
| `resources/sweetloader/sweetloader_rules_public_key.pem` | The public key the client verifies against |

All three are merged into the app's assets by `app/build.gradle`
(`assets.srcDirs += rootProject.file('resources')`), so the bundled copy is self-verifying.

## Scheme

RSA-SHA256 through the platform's own `java.security.Signature`
(`SweetLoaderRulesSignature.ALGORITHM = "SHA256withRSA"`). There is no bespoke padding or comparison
code: the format is one every signing tool already speaks, and the verifier is the one the platform
ships.

The signature covers the **exact bytes** of the file. Re-serialising the JSON changes those bytes
(key order, spacing), so a signature made over a parsed document would not match the file on disk.
Always sign the file, never a re-encoded copy.

## Signing

The private key is **not** in this repository and must never be committed: whoever holds it can
sign a rule file that patches any address in every user's game, which is exactly what this scheme
exists to prevent.

| Key | Where |
| --- | --- |
| Private (`sweetloader-rules-signing-key.pem`, RSA-3072, mode 600) | the release environment only |
| Public (`resources/sweetloader/sweetloader_rules_public_key.pem`) | the repository, bundled in the APK |

```bash
python3 scripts/sign_sweetloader_rules.py --key /path/to/sweetloader-rules-signing-key.pem
python3 scripts/sign_sweetloader_rules.py --verify      # checks the shipped pair
```

`openssl pkey -in <private.pem> -pubout -outform DER | sha256sum` is the key's fingerprint; it must
match the public key in the repository or the client will refuse everything signed with it.

### Rotation history

| Date | Fingerprint (SHA-256 of the SPKI DER) | Why |
| --- | --- | --- |
| 2026-12-01 | `e5aa3bd6 296e9007 5e5b9236 d8600482 489e9d45 4d08b226 d4423d75 8b2b3800` | The earlier pair had no private half anywhere in the project, so the rules could not be re-signed and 1.26.60+ stayed uncovered |
| 2026-12-02 | `049cd917 fbf88b4f f4a0160d 41293278 99445bc3 4e89ddeb 28079047 dfffb4c0` | The 2026-12-01 private half was lost, so the 1.26.66.01 rule could not be signed |

The private half lives outside the repository and is backed up there. Losing it means another
rotation, and a rotation means every already-installed build keeps using its bundled rules until it
updates the app, because the trust anchor is the public key compiled into the APK.

Sign the rule file and the signature together, from the same bytes, and commit both.

### Signing in CI

`.github/workflows/sign-rules.yml` (**Sign SweetLoader rules**) does the same job on a runner, using
the `SWEETLOADER_RULES_SIGNING_KEY` repository secret (the PEM private key, exactly as stored on
disk). Dispatch it on the branch that carries the edited rule file; it writes the key to
`$RUNNER_TEMP`, signs, verifies against the committed public key, runs both host test suites, and
commits only the `.sig` — so a second press is a no-op. A secret holding a different key fails the
verify step with a message naming the rotation, rather than shipping a pair the client would reject.

The key never reaches the log, and the runner is discarded afterwards; the secret is the only copy in
CI. It does not derive rules from an APK — `tools/gen-menu-rule` still runs on a machine with the
package in hand.

The signer writes `resources/sweetloader/sweetloader_signature_rules_source.json.sig` beside the rule
file. Commit the updated rule file **and** its signature together; a signature made before the last
edit to the rules will not verify.

## Verification in the client

`SweetLoaderSignatureRulesManager.refreshRemoteRules` fetches the rule file, then fetches
`<url>.sig`, and accepts the rule set only when `SweetLoaderRulesSignature.verify(...)` returns true
with the bundled public key. The behaviour is deliberately fail-closed:

* no bundled public key -> the remote path is closed and the bundled rules stay in use;
* a missing or malformed signature -> refused;
* a signature from a different key -> refused;
* a rule file that fails to verify -> the next source is tried, and the bundled rules remain the
  floor.

Only a verified rule set is written, and the recorded source is `remote-signed` so Diagnostics can
say the file was checked (`diagnostics_rules_remote` = "Remote (signature verified)").

## Rotating the key

A new key means a new `sweetloader_rules_public_key.pem` and a re-signed rule file. Because the client
holds only the public key, rotation is an app release: an old client cannot verify a rule file
signed with a new key, and will keep using its bundled rules until it is updated. That is the
intended failure mode — the client falls back rather than trusting an unverifiable file.

## CI

`.github/workflows/android.yml` runs `scripts/tests/sign_sweetloader_rules_test.py` (round trip,
tamper refusal, missing signature, and the shipped pair) and then
`python3 scripts/sign_sweetloader_rules.py --verify`, so a rule file committed without a matching
signature fails the build rather than silently disabling every remote rule set.
