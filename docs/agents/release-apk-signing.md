## Release signing: the APK people install must be the release-shaped, release-signed one

The reported pain was "every update forces an uninstall". That is Android refusing an APK signed by
a different key than the installed one, and the only way out is uninstalling — which wipes the
launcher's storage, worlds included. Two things caused it, and both are fixed:

- **The artifact was a debug build.** `.github/workflows/build.yml` used to run `assembleDebug` and
  upload `app-debug-apk`: signed with a per-runner debug key, so it could never update a release
  install. It now builds `assembleBeta` (the channel users download) plus `assembleRelease` as a
  compile gate, and uploads only a **signed** `CaramelClient-beta.apk` with its `.sha256` sidecar.
- **The beta channel fell back to the debug key on CI.** `signingConfigs.beta` reads
  `caramel.keystore.*` from `local.properties`, which is gitignored; a CI checkout has none, so the
  build silently fell back to `~/.android/debug.keystore`. Both `build.yml` and `android.yml` now
  restore the release key from the four secrets (`SIGNING_KEY_STORE` base64, `SIGNING_KEY_ALIAS`,
  `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`) into `local.properties` before building.

Rules that must not be regressed:

- **The no-key case selects `signingConfigs.debug`, it does not point `storeFile` at a path that may
  not exist.** `storeFile file('')` throws at configuration time, and pointing at
  `~/.android/debug.keystore` fails `:app:validateSigningBeta` on a runner where no debug build has
  ever run (measured: the `Build Release APK` job died with `Keystore file
  '/home/runner/.android/debug.keystore' not found`). Selecting the `debug` config lets AGP create
  that key itself, so a fork pull request still gets an installable beta — which the job then
  deliberately does not upload.

- **A secret cannot be read from a step `if:`**, so presence is turned into a job-level env flag
  once (`HAS_SIGNING_KEY: $&#123;&#123; secrets.SIGNING_KEY_STORE != '' &#125;&#125;`, escaped
  here because VitePress renders the raw form as a template) and the steps test
  `env.HAS_SIGNING_KEY == 'true'`.
- **Never publish a debug-signed APK.** On a fork pull request the secrets are absent; that run only
  proves the release variant compiles and says so with a `::warning::`, instead of uploading an APK
  somebody will install and then be unable to update.
- **`beta` stays unminified.** R8 on this tree produced a build whose game launch died in libfmod's
  `JNI_OnLoad`; `app/build.gradle` records that where the channel is defined. The download is the
  code shape that was tested, not the shrunk one.
- **Print the certificate digest at build time** (`apksigner verify --print-certs`, SHA-256). It is
  public — it is in every installed copy — and it is the only way a reviewer can tell the uploaded
  APK from one signed with a different key.
- **`applicationId` is `org.chimeramc.client` for debug, beta and release alike**, so an install of
  one replaces another when the signature matches. The `About` screen's build line distinguishes a
  locally built beta from a published one.

Verified locally: a beta APK built against a throwaway keystore is signed by that key
(`CN=Caramel CI Test`, SHA-256 `10c6a42c…d6c3`), not by the debug key, and `apksigner` verifies it.
What has not been verified here is the CI run itself, since the secrets only exist on the repository.

The workflow `name:` changed from "Build Debug APK" to "Build Release APK". If branch protection
lists the old check name as required, update it, or the new context will sit unrequired.

## Resolved 2026-12-02 (BETA12)

The BETA11 key (`CN=Caramel Client`, SHA-256 `C2:32:F5:…:7C:38`) was lost: it was not in the
workspace, git history, the owner's repos/gists/releases, the repository secrets, or the
`production` environment. BETA12 was signed with a **new** key instead, and that key is now stored:

- Keystore `/workspace/keys/CaramelClient-release.jks`, alias `caramelclient`, RSA 4096,
  SHA256withRSA, valid to 2054-04-19.
- Certificate SHA-256
  `2B:63:2B:88:20:7F:07:8E:7A:EC:6B:E3:9D:A3:B0:82:CC:DA:EC:C7:3D:0D:AD:F4:2D:DD:F9:73:41:35:3B:B0`.
- The four repository secrets are set. `Build Release APK` logs `HAS_SIGNING_KEY: true`, and
  `apksigner verify --print-certs` on the artifact reports that one certificate.
- `/workspace/keys/README.md` and `set-github-secrets.sh` restore the secrets on a new machine.

BETA11 users must uninstall once to install BETA12. From BETA12 onward every build uses this key, so
updates install in place. **Never rotate this key**: a new key forces every user to uninstall again,
which wipes their worlds.
