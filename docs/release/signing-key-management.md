# Signing key management

Every Android app is signed. Android installs an update only if it's signed with the **same key** as
the installed app. The keys here are DevFlow's identity on phones and on Google Play, so treat them like
the password to the whole app.

**Never** put a keystore, its password, or a signing settings file in:
- the repo (`.gitignore` blocks `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem`, `keystore.properties`, `signing*.properties`, `release.properties`, `uat.properties`)
- source files or frontend variables (`VITE_*`)
- `DevFlowArtifacts`
- documentation, chat messages, tickets, screenshots or logs

## The keys

| Key | Signs | Where | Passwords |
|---|---|---|---|
| **Upload key** (`devflow-upload`) | Production releases (`npm run android:release`), uploaded to Google Play | `%USERPROFILE%\.devflow\signing\release\devflow-upload.jks` | In your password manager only. The build asks for them. |
| **UAT key** (`devflow-uat`) | UAT release candidates for QA (`npm run android:release:uat`) | `%USERPROFILE%\.devflow\signing\uat\devflow-uat.jks` | In `uat.properties` beside it (an internal test key) |
| Debug key | Demo, DEV, UAT debug builds | `%USERPROFILE%\.android\debug.keystore` (made by Android Studio) | Android's standard public ones |

The certificate fingerprints (SHA-256) are not secret. They are **pinned in the repo** in
`android/signing-certificates.properties` (`prod`, `uat`, `debug`). The release script checks every
release against the pin for its kind, whichever settings file it was given:
- A production release can't be signed with the UAT or debug key, or the other way round.
- A production release is refused until `prod` is filled in.

Each artifact's `.json` also records the certificate.

### Upload key vs Google Play app signing key (approved: Play App Signing)

With **Play App Signing**, Google keeps the key that signs the app on users' phones (the *app signing
key*). You sign each upload with your **upload key**, and Google checks it, then re-signs.

- If the upload key is **lost or leaked**, the Play Console account owner asks Google to reset it.
  Updates continue, and users notice nothing.
- An APK you sideload, signed with the upload key, is **not** the same app as the one from Play
  (different signature). It can't update a Play install or the other way round. Don't hand out
  production APKs once Play distribution starts; use Play's testing tracks.

**Without Play** (sideloading only), the key you sign with is the app's identity forever:
- **Lost:** no update can ever install over existing copies. Every user must uninstall, which deletes
  the app's offline data and any changes not yet synced.
- **Leaked:** anyone could ship an "update" that phones accept.

The debug key has the same problem for the Demo and the debug builds QA may have. Back it up too (below).

## Creating the upload key (the owner does this, once)

Run this yourself in PowerShell. It asks for the password; nobody else should see it. Use a long,
random password from your password manager. With the PKCS12 format, the key password is the
keystore password.

```powershell
New-Item -ItemType Directory -Force "$env:USERPROFILE\.devflow\signing\release" | Out-Null
keytool -genkeypair -v `
  -keystore "$env:USERPROFILE\.devflow\signing\release\devflow-upload.jks" -storetype PKCS12 `
  -alias devflow-upload -keyalg RSA -keysize 4096 -validity 10950 `
  -dname "CN=DevFlow Upload Key, O=<your organisation>, C=<country code>"
```

- RSA 4096, valid 30 years (10,950 days). Google Play needs validity past 2033.
- The name (`-dname`) is visible to anyone who inspects the app. Don't put an email or a personal
  address in it.

Then read its fingerprint (it asks for the password again):

```powershell
keytool -list -v -keystore "$env:USERPROFILE\.devflow\signing\release\devflow-upload.jks" -alias devflow-upload
```

Then do two things with it:

1. **Pin it.** Put the `SHA256:` value after `prod=` in `android/signing-certificates.properties` (colons
   are fine), and commit that file. It's public information. Production releases are refused until
   this is done.
2. **Write the settings file** `%USERPROFILE%\.devflow\signing\release\release.properties`. It holds
   **no passwords**: the release script refuses one that does.

```properties
storeFile=devflow-upload.jks
keyAlias=devflow-upload
```

Restrict the folder to your Windows account:

```powershell
icacls "$env:USERPROFILE\.devflow\signing" /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F"
```

Run it on the folder only, never with `/T`. The files inside then inherit "your account only". With
`/T`, each file loses its inherited access and nobody can read it until access is restored.

Then record the fingerprint (not the password) in [release-checklist.md](release-checklist.md)'s
release record.

## Backup and recovery

1. **Two offline copies** of `devflow-upload.jks`, each encrypted. For example:
   - a USB drive encrypted with BitLocker To Go, kept away from the PC
   - a file attachment in your password manager, or an encrypted cloud vault
2. **The password lives in your password manager**, not next to the file copies. Someone who finds a
   backup must not also find the password.
3. Back up `%USERPROFILE%\.android\debug.keystore` the same way (the Demo and debug builds depend on
   it), and the UAT key folder.
4. **Test a restore once a year** and after any PC change. Copy a backup to a new folder, then list it:
   `keytool -list -v -keystore <copy>\devflow-upload.jks -alias devflow-upload`. It asks for the password
   from your password manager. The `SHA256:` must equal `prod` in `android/signing-certificates.properties`.
   Then delete the copy. (The release pipeline test refuses DevFlow's own keys on purpose; it's only for
   throwaway keys.)
5. **If the upload key is lost:** in Play Console, request an upload key reset (Setup > App signing).
   Make a new key as above and give Google its certificate (`keytool -export -rfc …`).
6. **If the upload key leaks:** reset it the same way at once, and change the password manager entry.
7. **Never** replace or rotate a key, or overwrite a keystore file, without the owner's explicit decision.

## The UAT key

An internal test key. QA's UAT release candidates must keep the same key so they can be updated in
place, and it must not be the production key. Its passwords may be in `uat.properties` (they protect
only internal QA builds), and the folder is restricted like the release one. If it's lost, QA
uninstalls and reinstalls the UAT app. Unsynced test changes on those phones are lost, so make sure
QA syncs first.

Settings file `%USERPROFILE%\.devflow\signing\uat\uat.properties` (created in Step 13):

```properties
storeFile=devflow-uat.jks
keyAlias=devflow-uat
storePassword=<random, generated>
keyPassword=<same>
certSha256=<its fingerprint, the same as uat= in android/signing-certificates.properties>
```

## How the build reads it

`android/app/build.gradle` reads the file named by `DEVFLOW_SIGNING_PROPERTIES`, and only when a
release task was asked for. It takes the passwords from `DEVFLOW_SIGNING_STORE_PASSWORD` /
`DEVFLOW_SIGNING_KEY_PASSWORD` when set (the release script asks for them and passes them only to
Gradle).

Gradle stops with an error:
- on a release build without signing settings. Releases are never unsigned or debug-signed.
- on Android Studio's "Generate Signed Bundle / APK", whose key would replace DevFlow's.

Error messages name missing settings, never their values.

Let the script ask for the password. Don't type `$env:DEVFLOW_SIGNING_STORE_PASSWORD = '...'`:
PowerShell keeps typed commands in its history file (PSReadLine), password included.

## Pipeline test (throwaway key)

To test the release pipeline without DevFlow's keys, make a throwaway key in a temporary folder:

```powershell
$t = "$env:TEMP\devflow-throwaway"; New-Item -ItemType Directory -Force $t | Out-Null
keytool -genkeypair -keystore "$t\throwaway.jks" -storetype PKCS12 -alias throwaway -keyalg RSA -keysize 2048 -validity 2 -dname "CN=DevFlow PIPELINE TEST, O=NOT FOR USE"
keytool -list -v -keystore "$t\throwaway.jks" -alias throwaway   # copy its SHA256
```

Write `$t\throwaway.properties` with `storeFile=throwaway.jks`, `keyAlias=throwaway`, `storePassword=`,
`keyPassword=` and `certSha256=`. A throwaway key's password may go in the file. Then:

```powershell
$env:DEVFLOW_RELEASE_DRY_RUN = '1'; $env:DEVFLOW_PROD_API_URL = 'https://devflow.invalid'
$env:DEVFLOW_SIGNING_PROPERTIES = "$t\throwaway.properties"; npm run android:release
```

Then delete `$t`, the `pipeline-test` artifacts folder, and the three variables. The script refuses a
pipeline test signed with any pinned DevFlow key.
