# APK distribution guide

**Every handover needs the owner's approval**: giving an APK to QA, installing on a tester's own phone,
uploading anywhere. Building an APK is not approval to distribute it.

## What to hand out, to whom

| Audience | Build | Notes |
|---|---|---|
| QA, before UAT starts | The frozen **DevFlow Demo** (`DevFlowArtifacts\demo\`) | Mock data, no server. Unchanged. |
| QA, UAT on the office network | **UAT release candidate** (`DevFlowArtifacts\uat\DevFlow-UAT-v…-rc…-<commit>.apk`) | Not debuggable, UAT key. Works only on the office network while the UAT PC is on ([uat-setup.md](../environments/uat-setup.md)). |
| Developers | DEV debug, local build | Never to QA or users. |
| Beta testers / users | **Google Play** testing track or production (AAB) | Approved plan: Play App Signing. Not sideloaded production APKs. |

A production APK (`DevFlow-v…-release.apk`) is for testing a release on your own devices only, unless
the owner decides otherwise. Once Play is used, a sideloaded production APK and the Play app can't
update each other ([signing-key-management.md](signing-key-management.md)).

## Before handing over

1. The build passed every check (its `.json` exists beside it, `checks` all present).
2. Check the SHA-256 again and send it with the file, so the receiver can compare:
   `Get-FileHash -Algorithm SHA256 <file.apk>`.
3. Send through a channel your organisation trusts (internal file share or MDM), never a public link.
4. Note it in the release record ([release-checklist.md](release-checklist.md)): file, SHA-256, who,
   when, approved by.

## Installing

```powershell
adb install "<path>\DevFlow-UAT-v1.0.0-rc1-<commit>.apk"
```

On a phone without adb, open the APK file and allow "Install unknown apps" for the file manager or
browser when Android asks. Turn it off again afterwards.

### When the phone already has another build of the same package

Android refuses an APK signed with a different key ("App not installed", or
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Uninstalling deletes that app's sign-in, offline data and
**any changes not yet synced**, so sync first (the sync indicator shows nothing pending).

| Installed | Installing | What to do |
|---|---|---|
| DevFlow UAT (debug, `npm run android:uat`) | UAT release candidate | Sync, then uninstall DevFlow UAT, then install. |
| UAT release candidate | A newer UAT release candidate | Install over it (`adb install -r`): same key, higher versionCode. |
| "DevFlow" debug (`com.jessrgomez.devflow`, 1.0, from before Step 13's local build change) | Production release, or the new "DevFlow Local" | Sync the old one, then uninstall it. The local build is now "DevFlow Local" (`.local`), a separate, empty app that never takes the production package. |
| DevFlow Demo | anything else | Nothing: different packages install side by side. |

## Never

- Rebuild the Demo and call it the QA copy (debug builds aren't byte-for-byte reproducible).
- Hand out a `pipeline-test` file (signed with a throwaway key).
- Label a UAT build as production, or a debug build as a release.
- Distribute automatically (CI, scripts): every handover is a person's decision.
