# Android builds by environment

One Android project (`android/`) builds these apps. They install side by side; each has its own storage,
phone database, sign-in and pending changes. The version comes from `android/version.properties`
([versioning-policy.md](../release/versioning-policy.md)).

| App | Command | Package | Version | Server |
|---|---|---|---|---|
| DevFlow Demo | `npm run android:demo` | `com.jessrgomez.devflow.demo` | `1.0.0-demo` | None (mock data) |
| DevFlow DEV | `npm run android:dev` | `com.jessrgomez.devflow.dev` | `1.0.0-dev` | `DEVFLOW_DEV_API_URL`, default `http://10.0.2.2:8080` |
| DevFlow UAT | `npm run android:uat` | `com.jessrgomez.devflow.uat` | `1.0.0-uat` | `DEVFLOW_UAT_API_URL`, **required** |
| DevFlow Local (local build) | `npm run android:sync`, then Android Studio / `gradlew assembleDebug` | `com.jessrgomez.devflow.local` | `1.0.0-local` | `DEVFLOW_ANDROID_API_URL`, default `http://10.0.2.2:8080` |
| DevFlow UAT release candidate | `npm run android:release:uat` | `com.jessrgomez.devflow.uat` | `1.0.0-uat` | `DEVFLOW_UAT_API_URL`, **required** |
| DevFlow (production) | `npm run android:release` | `com.jessrgomez.devflow` | `1.0.0` | `DEVFLOW_PROD_API_URL`, a public https address, **required** |

The first four are debug-signed test builds. The last two are release builds, not debuggable, signed with
their own keys; see [android-release-build.md](../release/android-release-build.md). The plain package
`com.jessrgomez.devflow` belongs to production alone. Before Step 13 the local build used it (as
"DevFlow" 1.0). On a phone or emulator with that install, sync it, then uninstall it: the new "DevFlow
Local" is a separate app and starts empty.

## How the DEV and UAT builds work

`scripts/build-android-apk.mjs`, step by step:

1. **Checks before building.** The environment is `dev` or `uat`. The address passes the address rules:
   https, or plain http to this computer, the emulator's `10.0.2.2` or a private network. The UAT build
   needs its address and never falls back to another one. Each environment reads only its own variable,
   so a DEV address in your shell can't end up in the UAT app. The target file must not exist, and no
   other build may be running (`android/.devflow-build.lock`).
2. **Pages.** `vite build --mode android` with `DEVFLOW_ENV` writes to its own folder
   (`dist-android-dev`, `dist-android-uat`). It builds in the environment, server, version and commit,
   plus a `devflow-build.json` describing them. `cap sync` copies those pages into the Android project.
3. **APK.** `gradlew assembleDebug -PdevflowEnv=<env>` sets the package, name and version. For UAT it
   also replaces the debug build's network rules with HTTPS only, plus plain http to the one server host
   when that is http (`-PdevflowHttpHost`).
4. **Reads the APK back** with `aapt` and its own zip reader: package, label, version, minimum and
   target SDK, and the packaged `devflow-build.json` (environment, server, commit). It also checks that
   no password, secret or token from `~/.devflow/env/*.env` appears in the app's files. Any mismatch,
   and the APK is not kept.
5. **Keeps it** at `%USERPROFILE%\DevFlowArtifacts\<env>\DevFlow-<ENV>-v<version>-debug-<commit>.apk`
   (or under `DEVFLOW_ARTIFACTS_DIR`), with a `.json` beside it holding the SHA-256 and what was
   checked. It never overwrites a file, never writes into the demo's folder, and never keeps APKs in
   the Gradle build folder (`gradlew clean` would delete them). A build from uncommitted changes is
   named `-dirty`.
6. **Puts the local build's pages back** in the Android project, whatever happened, like the demo
   script does. The next `gradlew assembleDebug` is the local build again.

Builds share `android/app/src/main/assets/public`, so run one at a time. The lock file enforces this
for DEV and UAT; don't run `npm run android:demo` alongside them (the demo script doesn't use the lock).
As a last line, every non-demo Gradle build first runs `checkDevflowPages`: the pages in the project
must be this build's environment (their `devflow-build.json`). A `DEVFLOW_ENV` left set in a shell,
or a DEV/UAT build stopped half-way, therefore stops the next build instead of producing "DevFlow Local"
with UAT pages. Gradle also refuses release builds of anything but `prod` and `uat`, and unsigned
release builds.

## Installing

```bash
adb install -r "%USERPROFILE%\DevFlowArtifacts\uat\DevFlow-UAT-v1.0.0-debug-<commit>.apk"
```

Different packages never replace each other, so the DevFlow Demo stays installed. Installing on a
tester's own phone, or handing an APK to QA, needs approval.

## In the app

- The DEV and UAT apps show a small **DEV** / **UAT** badge in the top bar and on the sign-in page.
- **Settings > Profile > About this app** shows the application, environment, version and build
  (commit), to include in bug reports. Neither shows the server address.
- Before signing in, before renewing a token or checking the session, and before every sync run, the
  app asks the server its environment (`GET /api/health`). If it's another environment's, sign-in is
  blocked (the password isn't sent), no token is sent (the phone stays signed in, as if offline) and
  nothing is synced. Pending changes stay on the phone; nothing is deleted.

## The QA Demo APK

The DevFlow Demo APK that QA has is frozen, so QA findings trace back to it. Its protected copy and
SHA-256 are kept in `%USERPROFILE%\DevFlowArtifacts\demo\`, outside the repo and the build folders.
`npm run android:demo` writes a new build to
`android/app/build/outputs/apk/demo/DevFlow-Demo-v1.0.0-debug.apk`. That is a different file, not the
QA copy: debug builds aren't byte-for-byte reproducible, so compare by package, version and behaviour,
never by assuming the checksum matches.

## Troubleshooting

| Message | Fix |
|---|---|
| `The UAT app needs DEVFLOW_UAT_API_URL` | Set it to the UAT server's address. |
| `must be https:// (plain http only for development addresses)` | A public address must be https. |
| `exists already; it is never replaced` | That commit's APK is already built. Move the old file away to rebuild. |
| `another Android build seems to be running` | Wait for it. If none is running, delete `android/.devflow-build.lock`. |
| `FAIL packaged environment` | Old pages were packaged. Check no other build ran at the same time, then build again. |
| `The Android project has the 'uat' pages, but this build is 'local'` | A DEV/UAT build was interrupted, or `DEVFLOW_ENV` is set in your shell. Unset it and run `npm run android:sync`. |
| `...no DevFlow pages for this build (demo pages, or none)` | The demo's pages are in the project (an interrupted demo build). Run `npm run android:sync`. |
| UAT app: "The DevFlow server didn't answer" on a phone | The UAT backend listens on 127.0.0.1 only: set `DEVFLOW_ADDRESS` to the LAN address in `uat.env`. |
