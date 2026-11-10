/*
 * Capacitor: the DevFlow Android app (android/). Read by `npx cap sync` / `cap run`, which copy the
 * result into the Android project, so set DEVFLOW_APP_URL before syncing, not at run time.
 *
 * Step 2, online only: the app shows DevFlow from a server (server.url), the same pages as the web
 * app, served with its API. Sign-in, CSRF and live updates then work exactly as on the web, with no
 * change to the backend (opening files isn't supported yet: src/platform/nativeApp.js). An app that works offline (later steps) will bundle the pages
 * instead and needs its own sign-in (device tokens); see README, "Android app".
 *
 *   DEVFLOW_APP_URL  The DevFlow address the app opens. Default: http://10.0.2.2:5173, the Vite dev
 *                    server on this computer as the Android emulator sees it (`npm run dev:android`).
 *                    A phone on the same network: http://<this computer's LAN address>:5173
 *                    (`npm run dev:android:lan`).
 *                    Anything else must be https://. Plain http only works in debug builds
 *                    (android/app/src/debug/res/xml/network_security_config.xml).
 *
 * ES module (package.json "type": "module") exported as module.exports, which the Capacitor CLI
 * loads with require(): this needs Node 22.12 or later (Capacitor 8 needs Node 22 anyway).
 */
const EMULATOR_DEV_URL = 'http://10.0.2.2:5173'

const appUrl = (process.env.DEVFLOW_APP_URL || EMULATOR_DEV_URL).trim().replace(/\/+$/, '')
checkAppUrl(appUrl)

const config = {
  appId: 'com.jessrgomez.devflow',
  appName: 'DevFlow',
  // The Vite build (`npm run build`). Copied into the app, though Step 2 shows the server's pages;
  // only the error page below is used from it.
  webDir: 'dist',
  server: {
    url: appUrl,
    // Shown when DevFlow can't be loaded (no network, server down, an error answer to the page). Its
    // "Try again" opens this address again; the page itself is public/app-unreachable.html.
    errorPath: `app-unreachable.html?retry=${encodeURIComponent(appUrl)}`,
  },
  // No Capacitor logs, debug builds included: they would print every plugin call's data to the
  // device log, local database values (and its passphrase, once) among them.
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

/** http:// only for this computer, the emulator's view of it, or a private IPv4 address (development). */
function checkAppUrl(url) {
  let parsed
  try {
    parsed = new URL(url)
  } catch {
    throw new Error(`DEVFLOW_APP_URL isn't a valid address: ${url}`)
  }
  if (parsed.protocol === 'https:') return
  const host = parsed.hostname
  const ipv4 = /^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(host)
  const development =
    host === 'localhost' ||
    (ipv4 && (/^127\./.test(host) || /^10\./.test(host) || /^192\.168\./.test(host) || /^172\.(1[6-9]|2\d|3[01])\./.test(host)))
  if (parsed.protocol !== 'http:' || !development) {
    throw new Error(`DEVFLOW_APP_URL must be https:// (plain http only for development addresses): ${url}`)
  }
}

export { config as 'module.exports' }
