# Release rollback guide

## The Android rule: there is no going back, only forward

Android never installs an update with a lower versionCode, and an installed app can't be downgraded
without uninstalling it, which deletes its offline data and unsynced changes. So an Android
"rollback" is a **new release with a higher versionCode, built from the last good code**.

### App problem, server fine

1. **Stop the spread.**
   - Play: Release > the release > **Halt rollout** (staged rollouts only).
   - Sideloaded or QA APKs: tell people not to install it, and remove the file from wherever it was shared.
2. **Build the fix-forward**:
   1. Check out the last good tag: `git switch -c hotfix/1.0.2 v1.0.0`.
   2. Raise `android/version.properties` above the bad release: same or newer versionName, **higher versionCode**.
   3. Commit, tag `v1.0.2`, and run `npm run android:release`.
3. Test it on a device ([release-checklist.md](release-checklist.md), device section), upload, and
   roll out.
4. Record the bad release as withdrawn in the release record. Never delete or overwrite its artifacts:
   they're the evidence.

**Data on the phones.** The app's local database migrates forward only (`src/offline/migrations.js`).
An app finding a newer schema than it knows refuses to open the database (`newer_schema`), so a
fix-forward built from older code couldn't open a database the bad release already migrated. Before
shipping it, check the bad release didn't add a local database migration. If it did, keep that
migration in the fix-forward instead of building straight from the old tag.

### Server problem

Follow [production-readiness.md](../environments/production-readiness.md) (Rollback):
- **App only:** redeploy the previous tag.
- **Schema change:** restore the pre-migration backup, then deploy the previous release.

Phones keep working offline meanwhile. Their pending changes wait, and sync conflicts are shown,
never overwritten. If a restore loses server data that phones already synced, their changes come back
as conflicts or "Access changed" items in the Sync panel.

### Old app, new server

Keep the API backward compatible for at least the previous app version, because people update late. If
a server change would break older apps, plan it as a MAJOR version
([versioning-policy.md](versioning-policy.md)): ship the app first, and change the server after most
phones have updated.

## The signing key

A compromised or lost **upload key** is handled through Play's upload key reset
([signing-key-management.md](signing-key-management.md)). It doesn't need a rollback; installed apps
are unaffected.
