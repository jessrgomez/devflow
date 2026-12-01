/*
 * Capacitor: the DevFlow Android app (android/). Read by `npx cap sync` / `cap run`, which copy the
 * result into the Android project, so set these before syncing (`npm run android:sync`), not at run
 * time.
 *
 * The app's pages are built into it (dist-android, `vite build --mode android`): it opens without a
 * network. It talks to the API at its own address, signing in with tokens instead of a cookie
 * (src/platform/deviceSession.js; opening files isn't supported yet: src/platform/nativeApp.js).
 *
 *   DEVFLOW_ANDROID_API_URL  The DevFlow API the app talks to. Default: http://10.0.2.2:8080, the API
 *                            on this computer as the Android emulator sees it. A phone on the same
 *                            network: http://<this computer's LAN address>:8080 (the API must listen
 *                            there: DEVFLOW_ADDRESS). Anything else must be https://. Plain http only
 *                            works in debug builds (android/app/src/debug/res/xml/network_security_config.xml).
 *                            Read by the Vite build (vite.config.js); checked here as well.
 *   DEVFLOW_APP_URL          Development only: show the pages of this server instead (the Vite dev
 *                            server, `npm run dev:android`: http://10.0.2.2:5173 from the emulator),
 *                            so changes show up without rebuilding the app. It passes /api on to the
 *                            API like it does for the browser. Unset: the built-in pages.
 *   DEVFLOW_ENV              dev or uat: the DevFlow DEV / UAT app's pages (dist-android-dev,
 *                            dist-android-uat; npm run android:dev / android:uat,
 *                            scripts/build-android-apk.mjs). UAT needs DEVFLOW_ANDROID_API_URL: it never
 *                            falls back to another server. prod: the production app's pages
 *                            (dist-android-prod; npm run android:release, scripts/build-android-release.mjs),
 *                            a public https:// server required, DEVFLOW_APP_URL refused. Unset: the local
 *                            build (dist-android, "DevFlow Local", com.jessrgomez.devflow.local).
 *   DEVFLOW_DEMO=1           The DevFlow Demo APK (`npm run android:demo`, scripts/build-demo-apk.mjs):
 *                            the demo build of the pages (dist-demo, mock data, no server). Unset:
 *                            the real app.
 *
 * ES module (package.json "type": "module") exported as module.exports, which the Capacitor CLI
 * loads with require(): this needs Node 22.12 or later (Capacitor 8 needs Node 22 anyway).
 */
import { androidBuildSettings, checkServerUrl } from './src/platform/serverUrl.js'

const { apiUrl, webDir, environment } = androidBuildSettings(process.env)
const devServerUrl = process.env.DEVFLOW_APP_URL ? checkServerUrl('DEVFLOW_APP_URL', process.env.DEVFLOW_APP_URL) : null
const demo = process.env.DEVFLOW_DEMO === '1'

// The same package Gradle gives this build (android/app/build.gradle decides it; this copy only keeps
// capacitor.config.json from naming another app). The plain one is production's alone. The demo build keeps what it always had
// (it is never rebuilt as what QA has; its package comes from Gradle).
const suffix = demo || environment === 'prod' ? '' : `.${environment || 'local'}`

const config = {
  appId: `com.jessrgomez.devflow${suffix}`,
  appName: 'DevFlow',
  // The Android build of the pages (`vite build --mode android`), or the demo's (`--mode demo`).
  // The Demo APK's own package name and label come from Gradle (-PdevflowDemo, android/app/build.gradle).
  webDir: demo ? 'dist-demo' : webDir,
  ...(devServerUrl && {
    server: {
      url: devServerUrl,
      // Shown when the dev server can't be loaded. Its "Try again" opens this address again; the
      // page itself is public/app-unreachable.html.
      errorPath: `app-unreachable.html?retry=${encodeURIComponent(devServerUrl)}`,
    },
  }),
  android: {
    // The built-in pages are https://localhost. A development API on plain http is then "mixed
    // content", which the WebView blocks unless allowed. Only for such an address: an https API
    // never needs it, and release builds refuse plain http anyway.
    allowMixedContent: !demo && !devServerUrl && apiUrl.startsWith('http:'),
  },
  // No Capacitor logs, debug builds included: they would print every plugin call's data to the
  // device log, local database values, tokens and the database passphrase among them.
  loggingBehavior: 'none',
  plugins: {
    // DevFlow is light only: dark status and navigation bar icons, also when the phone is in dark mode.
    SystemBars: { style: 'LIGHT' },
    // The local database (src/offline/) is SQLCipher-encrypted; its passphrase is kept in Android's
    // Keystore-backed storage. No biometric prompt.
    CapacitorSQLite: {
      androidIsEncryption: true,
      androidBiometric: { biometricAuth: false },
    },
  },
}

export { config as 'module.exports' }
