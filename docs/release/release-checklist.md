# Release checklist

Copy this list for each release, tick it in order, and keep it with the release record below. A box is
ticked only with evidence (a log, a file, a signed note), never from memory or because a build passed.

## 1. Decide

- [ ] The owner approved this release: version, what's in it, where it goes (QA, Play internal, production).
- [ ] [known-limitations.md](known-limitations.md) is up to date. No open release blocker for the
      chosen channel.
- [ ] Production: the production server is deployed, its `/api/health` says `"environment":"prod"`,
      and its https certificate is valid.

## 2. Prepare the commit

- [ ] `main` has everything. CI is green on the exact commit (frontend lint/test/build, backend verify, image).
- [ ] `npm test` and `npm run lint` pass locally (from PowerShell; Git Bash can't run vitest).
- [ ] Production: `npm ci` (dependencies exactly as the lockfile, nothing changed by hand), and no
      `.env*` files in the repo folder.
- [ ] `android/version.properties` raised: versionName per [versioning-policy.md](versioning-policy.md),
      versionCode higher than every build already handed out.
- [ ] Production: tagged `git tag -a v<version> -m "DevFlow <version>"` (annotated), and the tag pushed.
- [ ] Production: the upload key's certificate is pinned (`prod=` in `android/signing-certificates.properties`).

## 3. Build ([android-release-build.md](android-release-build.md))

- [ ] UAT candidate: `npm run android:release:uat`. Production: `npm run android:release`.
- [ ] Every check printed `ok`, and the `.json` exists beside each file.
- [ ] The signing certificate SHA-256 is the pinned one for that key (the script checks it; write it
      in the release record).

## 4. Test on devices

On at least one **physical** phone, plus the emulator. Write down the model and Android version.

- [ ] Install fresh. Install over the previous build of the same package (an update keeps sign-in and data).
- [ ] Sign in online. Wrong password. Sign out (offline data wiped).
- [ ] Each role (Admin, Manager, Member, Viewer): what they see and can do matches Team & Roles.
- [ ] Modules:
  - [ ] Dashboard (including a workspace with no projects; then create the first project and go back:
        the dashboard fills in)
  - [ ] Projects, Project Board
  - [ ] My Tasks, Issues & Bugs, QA Center
  - [ ] Team Chat, Releases, Team & Roles
  - [ ] Profile and Workspace Settings, Global Search, Notifications
- [ ] Offline:
  - [ ] airplane mode, then device-lock unlock (PIN, and biometrics where the phone has them)
  - [ ] a task change, a bug draft, a failed QA result
  - [ ] force-stop and reboot: still there
- [ ] Back online: sync sends each change exactly once (check the server). A conflict on a task and on a bug.
- [ ] A role removed while the phone was offline: sync shows "Access changed", nothing applied.
- [ ] Wrong server (e.g. the UAT app pointed at a DEV backend): sign-in blocked, nothing synced.
- [ ] Android back button, keyboard covering fields, rotation, 320 px wide screen.
- [ ] Attach a file and a photo (from the gallery) to a bug and to a QA result. The inputs open the
      file picker. The camera flow isn't used today.

## 5. Sign-off and hand over

- [ ] Written sign-off from the QA lead (not the developer): tester, date, device, APK SHA-256,
      pass/fail per section, defects found (GitHub issues).
- [ ] No open Critical/High defect, or the owner accepted each one in writing.
- [ ] The owner approved the handover ([apk-distribution-guide.md](apk-distribution-guide.md) /
      [google-play-preparation.md](google-play-preparation.md)).
- [ ] Release record filled in (below).

## Release record

| Date | Version (code) | Build | Tag / commit | File | SHA-256 | Signing cert SHA-256 | Tested by / device | Approved by | Where it went |
|---|---|---|---|---|---|---|---|---|---|
| | | | | | | | | | |

Keys:

| Key | Certificate SHA-256 |
|---|---|
| Upload key `devflow-upload` | not created yet (then: `prod=` in `android/signing-certificates.properties`) |
| UAT key `devflow-uat` | `eda81b8f6da6cbe16b26c0a665ac21716dd2434e9a13e6c05b6edff3e78bbc1d` |
| Debug key (Demo, debug builds) | `953e6c268a3082446f87ba8726c974b3ef7e967c340b514e9500aa76d5b8eb92` |
| Google Play app signing key | after the first Play upload |
