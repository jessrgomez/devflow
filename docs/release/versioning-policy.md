# Versioning policy

## One place: `android/version.properties`

```properties
versionName=1.0.0
versionCode=1
```

`android/app/build.gradle` and both build scripts read it. Change it in a commit of its own, before
building ("Version 1.0.1 (3)").

## versionName: `MAJOR.MINOR.PATCH`

| Change | Example | When |
|---|---|---|
| PATCH | 1.0.0 → 1.0.1 | Fixes only |
| MINOR | 1.0.1 → 1.1.0 | New features, nothing removed |
| MAJOR | 1.1.0 → 2.0.0 | Breaking changes (e.g. an app that needs a newer server, or data that won't sync with an older app) |

Each build shows which environment it belongs to:

| Build | versionName | Example |
|---|---|---|
| Production | `X.Y.Z` | `1.0.0` |
| UAT (debug and release candidate) | `X.Y.Z-uat` | `1.0.0-uat` |
| DEV | `X.Y.Z-dev` | `1.0.0-dev` |
| Local (Android Studio) | `X.Y.Z-local` | `1.0.0-local` |
| DevFlow Demo | fixed `1.0.0-demo`, versionCode 1 | The QA copy is never rebuilt |

The app also shows its commit under Settings > Profile > About this app (DEV and UAT), and every
artifact's file name and `.json` record the commit.

## versionCode: a whole number that only goes up

- **Raise it by one for every build that leaves your PC**: a production release, a UAT release
  candidate handed to QA, a Play upload. Android and Google Play refuse to install an update whose
  versionCode isn't higher than the installed one.
- **Never lower it, never reuse it.** The release script refuses a versionCode that isn't higher than
  every release of that app already kept in its artifacts folder.
- A rollback is a new build with a **higher** versionCode ([release-rollback-guide.md](release-rollback-guide.md)).
- Each package has its own sequence: production (`com.jessrgomez.devflow`), UAT (`.uat`), DEV (`.dev`).
  One counter for all of them is simplest, and that's what `version.properties` does: numbers will
  skip in each package, which is fine.
- The production package has never been distributed, so it starts at 1.

## Production releases

- The release commit carries an annotated tag `v<versionName>` (`git tag -a v1.0.0 -m "DevFlow 1.0.0"`).
  The release script refuses to build production without it.
- Record each release in [release-checklist.md](release-checklist.md)'s release record: version,
  versionCode, tag, commit, SHA-256 of APK and AAB, signing certificate, date, approver.

## Already distributed (don't reuse)

| Package | versionName | versionCode | Where |
|---|---|---|---|
| `com.jessrgomez.devflow.demo` | 1.0.0-demo | 1 | QA (the frozen Demo APK) |

DEV and UAT debug builds (versionCode 1) were only installed on the emulator. Builds with the old
`com.jessrgomez.devflow` 1.0 (1) debug package (before Step 13 the local build used it) are
development installs; uninstall them before installing a production release
([apk-distribution-guide.md](apk-distribution-guide.md)).

`package.json` and the backend `pom.xml` keep their own `0.1.0`: they aren't distributed, and the
Android version is the one users see.
