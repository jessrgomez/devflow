# Known limitations

What a release of DevFlow 1.0.0 does **not** do or guarantee, as of Step 13 (2026-12-01). Each row is
either a blocker or accepted for now as a known limitation, as the owner decided for Step 13. Add to it
when a release finds new ones.

## Release blockers (production)

| Limitation | Why it blocks | What clears it |
|---|---|---|
| No production server, domain or TLS certificate exists | A production build has no server to talk to; the script refuses to build without an approved https address | Hosting decision and deployment ([production-readiness.md](../environments/production-readiness.md)) |
| UAT has not been run or signed off | No evidence the app works for real users on real phones | UAT on physical phones with a written sign-off ([release-checklist.md](release-checklist.md)) |
| No real-device testing | Biometrics, the real Keystore, OEM battery/network behaviour, camera attachments and offline Meetings are untested on devices | The device section of the checklist on at least one physical phone, including its Offline Meetings checks |
| The upload key doesn't exist yet | Nothing can be signed for production | The owner creates it ([signing-key-management.md](signing-key-management.md)) |
| No Play Console account | Approved channel is Play | [google-play-preparation.md](google-play-preparation.md) |

## Accepted for now (security)

| Limitation | Risk | Notes |
|---|---|---|
| Unlocking offline access with the device lock is a check in the app's code. The stored data doesn't depend on it cryptographically | On a rooted phone, the offline snapshot and refresh token can be read without unlocking | Approved Step 4 design. Release builds aren't debuggable, which removes the `adb` route. |
| Signing out deletes the phone database's rows but doesn't compact the file | Deleted data stays in the file until overwritten. It is still SQLCipher-encrypted. | The passphrase stays on the device |
| The sign-in lockout (5 failures / 15 minutes) counts per email, in memory | Someone who knows an email can lock that person out for 15 minutes. Limits reset on server restart. | Backend change, later |
| UAT on the office network uses plain http to its one host | UAT passwords and tokens cross the LAN unencrypted | Test accounts only. A hosted UAT would be https. |
| An access token can reach a different server swapped in at the same address while the app is open | Up to 15 minutes of one token's validity | Documented in [environment-architecture.md](../environments/environment-architecture.md) |
| The live-updates WebSocket ticket is in the URL | It may appear in proxy logs | One-time use |
| The debug key (`~/.android/debug.keystore`) signs the Demo and debug builds | If it's lost, QA must uninstall to update | Back it up ([signing-key-management.md](signing-key-management.md)) |

## Accepted for now (build and quality)

| Limitation | Notes |
|---|---|
| Offline Meetings (Android app) is read-only and holds only what was kept, not all meeting history | Nothing about meetings changes offline. Kept ahead of time at most every 15 minutes, for projects with `meetings.view`: the upcoming list (62 days), the newest Past meetings page, the Decision Log, templates, and for the 10 soonest meetings their sections, with the minutes of the newest date only and the first page of history. Other dates' minutes, revisions and earlier pages are there only if opened online. Copies 7 days old or more are never shown. Attachments are metadata only (no file opens offline). See the [developer guide](../developer-guide.md) (offline Meetings). |
| The offline Decision Log (Android app) is only the latest server response kept on the phone | Offline, search and filters run on that copy: at most the newest 500 decisions (the server's list limit), as of the last sync. Older decisions, and changes made since, aren't there. |
| Code shrinking (R8) is off | Approved for the first releases: R8 needs keep rules for the plugins and a full regression run. The APK is ~14 MB. |
| No automated UI, end-to-end or device tests | The frontend unit tests and the backend unit and integration tests run in CI on every pull request. Screens are tested by hand. |
| The release script and the Gradle build guards have no automated tests | Checked by hand in Step 13: a pipeline test (throwaway key) passed all checks for the APK and the AAB, a wrong certificate was caught, and each refusal was tried. Repeat a pipeline test after changing them. |
| The release script checks `node_modules` with `npm ls --all` | That doesn't see files changed by hand inside a package. Run `npm ci` before a production release (checklist). |
| `npm test` fails 42/42 in Git Bash on Windows (vitest loads twice through the lowercase `c:` path) | Run it from PowerShell or cmd. CI on Linux is unaffected. |
| The `uat` and `prod` backend profiles never start in a test | Their start-up checks have unit tests (`EnvironmentGuardTest`) |
| CI doesn't build the Android app | Release builds are made on the owner's PC with the release script. A broken `android/version.properties` would only show in a local Android build. |
| The local build moved to `com.jessrgomez.devflow.local` ("DevFlow Local") | A phone or emulator with the old local "DevFlow" (`com.jessrgomez.devflow`, 1.0) keeps that app, its sign-in and its unsent changes. Sync it, then uninstall it. The new local app starts empty. |
| The FileProvider's camera path isn't used today | DevFlow's attachment and evidence inputs open the file picker, not the camera |
| Release approvals (Releases module, step 4c) aren't built | A release is planned and tracked, not approved in the app |
| Member Schedule / Gantt chart doesn't exist | Not part of 1.0.0 |
| UAT runs on one PC (DHCP address 10.28.3.72) | If the address changes, rebuild the UAT app and update `uat.env` and the firewall rule |
| The emulator's quickboot snapshot drops installed apps on restart | Start it with `-no-snapshot-save` when testing restarts |

## Fixed in Step 13

- The dashboard no longer stays on loading placeholders when the workspace has no projects. It says
  "No projects yet": "Create the first project" for those who may create one, and "A manager or admin
  can add you" for others, with the Projects link only for those who may open it. The first project to
  appear (created, or someone adds you) becomes the selected one, so the dashboard fills in without a
  reload.
- The production app's Settings > Profile shows "About this app" (version and build) for support.
- The shared demo password is only in the development server's build, not in any built app.
- The FileProvider shares only the app's camera photo folder.
- The production backend refuses an empty `DEVFLOW_CORS_ORIGINS`. UAT and production accept only
  `classpath:db/migration` as Flyway location (read as Spring binds it, lists included), so the demo
  data can't be migrated into them.
- The production app refuses any non-public server address (private, local, link-local, IPv6 literals,
  single-label names).
- Release signing is pinned to the repo's certificate list.
- The local build no longer uses the production package.
