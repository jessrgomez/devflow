# Android release build

How a signed DevFlow release is built and checked. For the test builds (Demo, DEV, UAT debug), see
[android-build-guide.md](../environments/android-build-guide.md).

| Build | Command | Package | Signed with | Output |
|---|---|---|---|---|
| Production | `npm run android:release` | `com.jessrgomez.devflow`, "DevFlow" | the upload key ([signing-key-management.md](signing-key-management.md)) | `DevFlowArtifacts\production\DevFlow-v<version>-release.apk` and `.aab` |
| UAT release candidate | `npm run android:release:uat` | `com.jessrgomez.devflow.uat`, "DevFlow UAT" | the UAT key | `DevFlowArtifacts\uat\DevFlow-UAT-v<version>-rc<versionCode>-<commit>.apk` |
| Pipeline test | `DEVFLOW_RELEASE_DRY_RUN=1 npm run android:release` | as production | a throwaway key ([how](signing-key-management.md#pipeline-test-throwaway-key)), never DevFlow's | `DevFlowArtifacts\pipeline-test\…-PIPELINE-TEST-<commit>.*`: delete after checking |

`DevFlowArtifacts` is `%USERPROFILE%\DevFlowArtifacts` (or `DEVFLOW_ARTIFACTS_DIR`). Building a
release never installs, distributes or uploads it.

## Before you start

- **Production only:** an approved production server with a valid https certificate. Without one,
  don't build a production release; build the UAT release candidate instead.
- The commit you want to release, with no uncommitted changes, and no local `.env*` files in the repo
  folder (vite would read them). Production also needs the **annotated** tag `v<versionName>` on it:
  `git tag -a v1.0.0 -m "DevFlow 1.0.0"`.
- `node_modules` exactly as `package-lock.json` says. The script checks with `npm ls --all`, which
  doesn't see files changed by hand inside a package. For production, run `npm ci` first.
- `android/version.properties` raised for this build ([versioning-policy.md](versioning-policy.md)).
- The signing settings file and keystore, and the key's certificate pinned in
  `android/signing-certificates.properties` ([signing-key-management.md](signing-key-management.md)).
- **Production only:** bundletool, to check the AAB: `%USERPROFILE%\.devflow\tools\bundletool-all-1.18.3.jar`
  (from github.com/google/bundletool, SHA-256 recorded beside it), or `DEVFLOW_BUNDLETOOL_JAR`.
- JDK 21, Node 22, the Android SDK (build-tools with `aapt`, `aapt2`, `apksigner`, `zipalign`).

## Production

Run it yourself in a terminal (PowerShell): it asks for the keystore password without showing it.

```powershell
$env:DEVFLOW_PROD_API_URL = 'https://devflow.example.com'   # the approved production address
npm run android:release
```

## UAT release candidate

A release (not debuggable) build of the UAT app for QA, signed with the UAT key. It still talks to
the UAT server only, and still uses plain http to that one host when UAT is on the office network.

```powershell
$env:DEVFLOW_UAT_API_URL = 'http://10.28.3.72:8081'   # the UAT server, as in uat.env
npm run android:release:uat
```

It can't be installed over the debug UAT app (different key): uninstall that first
([apk-distribution-guide.md](apk-distribution-guide.md)).

## Variables

| Variable | Meaning |
|---|---|
| `DEVFLOW_PROD_API_URL` / `DEVFLOW_UAT_API_URL` | The server. Required. Production: a public `https://` address (no private or emulator address, no default). |
| `DEVFLOW_SIGNING_PROPERTIES` | The signing settings. Default `%USERPROFILE%\.devflow\signing\release\release.properties` (production) or `…\signing\uat\uat.properties` (UAT). Must be outside the repo. Required for a pipeline test (a throwaway key). |
| `DEVFLOW_SIGNING_STORE_PASSWORD` / `DEVFLOW_SIGNING_KEY_PASSWORD` | The passwords, if not in the settings file. When unset, the script asks for them. Never pass them as `-P` arguments. |
| `DEVFLOW_BUNDLETOOL_JAR` | bundletool-all, if not in `%USERPROFILE%\.devflow\tools\`. |
| `DEVFLOW_ARTIFACTS_DIR` | Where artifacts go. Default `%USERPROFILE%\DevFlowArtifacts`. |
| `DEVFLOW_RELEASE_DRY_RUN=1` | Production pipeline test with a throwaway key: no tag needed, written to `pipeline-test\`, labelled not for use. |
| `DEVFLOW_APP_URL` | Ignored: release builds always have their pages built in. The production settings refuse it; the script removes it. |

## What the script does (`scripts/build-android-release.mjs`)

1. **Refuses** before building:
   - uncommitted changes or new files
   - local `.env*` files
   - `node_modules` not matching the lockfile
   - production without the annotated `v<version>` tag
   - a versionCode not higher than a release already kept in the target folder (subfolders included)
   - a missing, private, local or plain-http production server
   - missing signing settings, keystore or alias
   - certificate problems:
     - no pinned certificate for this kind of build
     - a settings file whose `certSha256` differs from the pin
     - production passwords kept in the settings file
     - a pipeline test with a DevFlow key
   - a target file that already exists
   - another Android build running
2. **Builds the pages** (`vite build --mode android`, `DEVFLOW_ENV=prod` or `uat`) into their own folder,
   with the environment, server, version and commit, then `cap sync`.
3. **Builds the app**: `gradlew --no-daemon assembleRelease` (and `bundleRelease` for production) with
   `-PdevflowEnv=<env>`. The signing passwords reach that Gradle process only, as environment variables.
   No daemon keeps them afterwards.
4. **Checks the result**, and keeps nothing if any check fails.
   - **APK:**
     - `apksigner verify`: verifies, exactly one signer, the pinned certificate, not "Android Debug",
       both v2 and v3 signatures
     - `aapt`: package, label, version, not debuggable
     - `zipalign -c -P 16`: 16 KB aligned in the zip, and every native library's ELF LOAD segments
       aligned to 16 KB
     - the network rules: production has no plain http at all; UAT allows plain http to its one host
   - **AAB:**
     - `bundletool validate`
     - its manifest: package, version, not debuggable
     - `jarsigner -verify` and `keytool -printcert`: exactly one signer, the pinned certificate
     - its native libraries' ELF alignment
   - **Both:**
     - the packaged `devflow-build.json`: environment, server, version, commit
     - `capacitor.config.json`: no development server; production allows no mixed content
     - no keystore or signing settings inside
     - none of the local backend passwords, the signing passwords, the shared demo password or a
       development address (`http://10.0.2.2`, `http://localhost`, `http://127.0.0.1`) in the files
5. **Keeps it**: copied to the target folder, set read-only, with a `.json` beside each file. The
   `.json` records the SHA-256, size, package, version, environment, server, commit, tag, signing
   certificate SHA-256, toolchain (Node, Java, Gradle, Android Gradle plugin, build-tools, bundletool
   and its SHA-256) and every check. It never overwrites a file. If keeping one file fails, the others
   from that run are removed too. The signed files are removed from the Gradle build folder, including
   after Ctrl+C.
6. **Puts the local build back** (`npm run android:sync`), whatever happened.

Gradle refuses the wrong builds even outside the script (`android/app/build.gradle`):
- a release build other than `prod` or `uat`, which covers the local build, DEV and the Demo
- an unsigned release build
- Android Studio's "Generate Signed Bundle / APK"
- a `prod` debug build
- `-PdevflowHttpHost` outside UAT
- `clean` in the same run as a UAT build

So `gradlew assemble` and `gradlew build`, which build both debug and release, stop with an error. Use
`assembleDebug` or the npm scripts.

The script's checks have no automated tests. They were checked by hand in Step 13: a pipeline test
passed every check, a wrong certificate was caught, and each refusal was tried
([known-limitations.md](known-limitations.md)).

## Verifying a kept artifact again

```powershell
$bt = "$env:LOCALAPPDATA\Android\Sdk\build-tools\37.0.0"
Get-FileHash -Algorithm SHA256 <file.apk>          # compare with the .json
& "$bt\apksigner.bat" verify --print-certs <file.apk>  # certificate SHA-256 = signingCertSha256
jarsigner -verify <file.aab>; keytool -printcert -jarfile <file.aab>
java -jar "$env:USERPROFILE\.devflow\tools\bundletool-all-1.18.3.jar" validate --bundle=<file.aab>
```

## Troubleshooting

| Message | Fix |
|---|---|
| `isn't tagged v1.0.0` | Tag the release commit (production only). |
| `already has versionCode N` | Raise `versionCode` in `android/version.properties` and commit. |
| `exists already; it is never replaced` | This version is already built. Raise the version; never replace a kept release. |
| `no signing settings at …` | Create the settings file ([signing-key-management.md](signing-key-management.md)) or set `DEVFLOW_SIGNING_PROPERTIES`. |
| `FAIL … signed with the expected key` | The keystore isn't the one `certSha256` names. Check you're using the right keystore; never change `certSha256` to make it pass. |
| `SDK location not found` (running Gradle yourself) | Set `ANDROID_HOME` to `%LOCALAPPDATA%\Android\Sdk`. The scripts do this themselves. |
| `Release builds are only made for -PdevflowEnv=prod or uat` | Use the npm scripts. Android Studio's Run builds the local debug app only. |
