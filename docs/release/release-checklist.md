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
- [ ] Offline Meetings (read-only; [developer guide](../developer-guide.md), offline Meetings). Required for every
      release, on the physical phone and the emulator; automated tests don't replace it.
  - [ ] Prepare online: open Meetings of a project, wait a few seconds (kept ahead of time), and open a meeting, its
        minutes, Past meetings, Decisions and Templates (as someone who schedules meetings).
  - [ ] Airplane mode, then unlock: the list shows 14 days with "Offline, read-only… Saved on this phone: <date>
        (<how long ago>)"; no Schedule, Edit, Cancel, Join or Save as template.
  - [ ] A meeting kept ahead of time but never opened: its details and sections show. A meeting not kept: "Summary
        only" (from the list) or "No offline data yet".
  - [ ] Minutes: the newest date reads; another date says it isn't saved. No write, publish, revise, export or
        action item status change.
  - [ ] Attachments: names and sizes only. No preview, download, attach or remove.
  - [ ] History: the first page only, and "Earlier history isn't saved on this phone".
  - [ ] Standup, Bug Review and Sprint Review: read-only. No update, blocker or decision actions. "Back to the
        latest day" from a standup day not saved.
  - [ ] Decision Log: search and filters work offline. No Record decision, Edit or Status.
  - [ ] Templates: listed for someone who schedules meetings, with no actions; the tab is hidden for others.
  - [ ] Force-stop and reboot while offline: still there.
  - [ ] Network on, server stopped: "DevFlow can't reach the server…" with the copy saved.
  - [ ] Back online: "Back online" shows in the top bar for a few seconds; the notes go, actions come back, data
        refreshes. In the server's log, no repeated burst of Meetings requests within 15 minutes after resume or
        reconnect.
  - [ ] `meetings.view` removed from the tester in one project (online): after the next online check, that
        project's meetings are gone offline.
  - [ ] Sign out, sign in as someone else, go offline: none of the previous person's meetings show.
  - [ ] **Mandatory on the physical phone** (the emulator doesn't replace these four):
    - [ ] Update over `main` with changes waiting: install the DEV build of `main` (same package and signing
          key), sign in, go offline, and make a task change, a bug draft and a failed QA result. Install this
          build over it (`adb install -r`; never uninstall in between, which deletes the offline data). Unlock:
          the three changes are still waiting. Back online: each is sent exactly once (check the server), and
          Meetings are then kept on the phone (the "Prepare online" check above works).
    - [ ] 7-day expiry: offline, force-stop DevFlow, turn off automatic date and set the date 8 days ahead, then
          open DevFlow. It shows the sign-in page with "Your offline session has expired. Reconnect and sign in
          again."; no Meetings or other saved data show. Turn automatic date back on, go online and sign in:
          everything loads again.
    - [ ] Sign-in ended by the server while offline: with the phone offline, change the tester's password from
          the web app. Back online, DevFlow shows the sign-in page ("Your offline session has expired…") and no
          Meetings, and offline access doesn't open (airplane mode) until they sign in again. The same person
          signs in again online: Meetings show; wait a few seconds, then airplane mode and unlock: the copies
          saved on this phone show again.
    - [ ] 320 px wide (Display size at its largest, or `adb shell wm density <screen width in px ÷ 2>`, then
          `adb shell wm density reset`), portrait: as someone who schedules meetings, all four Meetings tabs
          (Templates included) fit, none cut off or overlapping, and the page doesn't scroll sideways.
- [ ] A phone without a screen lock (no offline access): airplane mode while signed in shows "Offline" in the top
      bar, not "Checking…" for ever; turning it off shows "Back online".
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
