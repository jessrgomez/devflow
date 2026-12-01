# Google Play preparation

**Nothing here has been done.** Creating the Play Console account, the app, or uploading an AAB each
needs the owner's explicit approval. The approved plan is Play with **Play App Signing**; the key you
create is the upload key ([signing-key-management.md](signing-key-management.md)).

## Already in place

- **Package:** `com.jessrgomez.devflow`, never distributed before.
- **Version:** versionName/versionCode from `android/version.properties`, so versionCode can only go up.
- **Target and minimum SDK:** target API 36 meets Play's 2026 target requirement (confirm the current
  rule in Play Console), minSdk 24.
- **16 KB page size:** the native library (SQLCipher) is 16 KB aligned, and the build checks it.
- **Signed AAB:** `npm run android:release` builds it and checks it (bundletool validate, signature).
- **Permissions:** internet, network state, biometric/fingerprint (for the device-lock prompt). No
  location, contacts, camera permission (photos come through the system's file picker), storage, or
  background services.
- **Data:**
  - backups and device-transfer are off
  - the phone database is encrypted (SQLCipher), and the tokens are in Android Keystore-backed storage
  - HTTPS only to the production server

## Needed before the first upload

1. **A production server** with its https address, running the `prod` backend
   ([production-readiness.md](../environments/production-readiness.md)). Play reviewers need to sign in.
2. **A Play Console developer account** (one-time US$25), with the owner's identity verification.
   Organisation accounts need a D-U-N-S number.
3. **A privacy policy URL** (required: the app handles account data). It should cover:
   - what's collected: name, email, work items, comments, attachments
   - where it's stored: your server, and an encrypted copy on the phone
   - who can see it: workspace members, by role
   - retention and deletion: how a user or admin deletes an account
4. **The store listing:** app name, short and full description, icon 512×512, feature graphic 1024×500,
   at least 2 phone screenshots, category (Productivity / Business), contact email.
5. **App content forms in Play Console:**
   - **Data safety:**
     - collected: name, email address, user IDs, app interactions, files the user uploads (attachments)
     - encrypted in transit: yes
     - users can request deletion: say how
     - not shared with third parties
     - no ads or analytics SDKs
   - **App access:** reviewers need a sign-in. Give a review account on the production server with a
     non-admin role, and remove it after review.
   - **Content rating questionnaire, target audience** (adults, workplace), **ads: none**.
6. **Testing tracks first:**
   - Internal testing (up to 100 testers, no review wait)
   - then closed testing
   - then production with a **staged rollout** (e.g. 10% → 50% → 100%)

   New personal developer accounts must run a closed test (currently 12+ testers for 14 days) before
   production access. Check the current rule.

## The first upload (when approved)

1. Build: `npm run android:release` on the tagged commit ([android-release-build.md](android-release-build.md)).
2. Play Console > Create app > package `com.jessrgomez.devflow`.
3. Setup > App signing: keep **"Let Google manage and protect your app signing key"** (the default). Your
   `devflow-upload` key becomes the upload key.
4. Testing > Internal testing > Create release > upload `DevFlow-v<version>-release.aab`. Release notes
   come from the release record.
5. Record Google's **app signing key certificate** SHA-256 (Setup > App signing) in the release record.
   Installs from Play carry that certificate, not the upload key's.
6. Add testers, roll out to internal testing, and run the release checklist's device tests on a Play install.

## Each later release

1. Raise the version, tag, build.
2. Upload to internal testing, test, then promote to closed or production with a staged rollout.
3. Watch Play Console's Android vitals (crashes, ANRs) during the rollout. Halt the rollout if needed
   ([release-rollback-guide.md](release-rollback-guide.md)).
