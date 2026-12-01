# Known limitations

What a release of DevFlow 1.0.0 does **not** do or guarantee, as of Step 13 (2026-12-01). Each row is
either accepted by the owner or a blocker, as marked. Add to it when a release finds new ones.

## Release blockers (production)

| Limitation | Why it blocks | What clears it |
|---|---|---|
| No production server, domain or TLS certificate exists | A production build has no server to talk to; the script refuses to build without an approved https address | Hosting decision and deployment ([production-readiness.md](../environments/production-readiness.md)) |
| UAT has not been run or signed off | No evidence the app works for real users on real phones | UAT on physical phones with a written sign-off ([release-checklist.md](release-checklist.md)) |
| No real-device testing | Biometrics, the real Keystore, OEM battery/network behaviour, and camera attachments are untested | The device section of the checklist on at least one physical phone |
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
| Code shrinking (R8) is off | Approved for the first releases: R8 needs keep rules for the plugins and a full regression run. The APK is ~14 MB. |
| No automated UI, end-to-end or device tests | 467 unit tests (frontend) and the backend unit and integration tests run in CI. Screens are tested by hand. |
| `npm test` fails 42/42 in Git Bash on Windows (vitest loads twice through the lowercase `c:` path) | Run it from PowerShell or cmd. CI on Linux is unaffected. |
| The `uat` and `prod` backend profiles never start in a test | Their start-up checks have unit tests (`EnvironmentGuardTest`) |
| CI doesn't build the Android app | Release builds are made on the owner's PC with the release script |
| Release approvals (Releases module, step 4c) aren't built | A release is planned and tracked, not approved in the app |
| Member Schedule / Gantt chart doesn't exist | Not part of 1.0.0 |
| UAT runs on one PC (DHCP address 10.28.3.72) | If the address changes, rebuild the UAT app and update `uat.env` and the firewall rule |
| The emulator's quickboot snapshot drops installed apps on restart | Start it with `-no-snapshot-save` when testing restarts |

## Fixed in Step 13

- The dashboard no longer stays on loading placeholders when the workspace has no projects.
- The shared demo password is only in the development server's build, not in any built app.
- The FileProvider shares only the app's camera photo folder.
- The production backend refuses an empty `DEVFLOW_CORS_ORIGINS`, and refuses the demo data in UAT or production.
- The local build no longer uses the production package.
