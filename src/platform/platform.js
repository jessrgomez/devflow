/*
 * Where this copy of DevFlow runs. Kept free of imports so services can ask without pulling in stores.
 */

/**
 * True inside an Android APK: Capacitor's native bridge, which the app adds to the page before it
 * loads, defines window.Capacitor. Checked without importing @capacitor/core, so the web bundle
 * doesn't grow.
 */
export function isAndroidShell() {
  return typeof window !== 'undefined' && window.Capacitor?.isNativePlatform?.() === true
}

/**
 * True inside the Android app, with its device sign-in, phone database and offline work. Not in the
 * DevFlow Demo APK (src/demo/), which runs like the web app on mock data, with only the phone's back
 * button added (nativeApp.js). VITE_APP_MODE is set at build time (demoMode.js).
 */
export function isNativeApp() {
  return import.meta.env.VITE_APP_MODE !== 'demo' && isAndroidShell()
}

/**
 * The API's address, without a trailing slash. In a browser: '' (this origin; the session cookie
 * goes along). In the Android app: the server built into it (`npm run android:sync`,
 * DEVFLOW_ANDROID_API_URL), or '' while it shows pages from a development server (DEVFLOW_APP_URL),
 * which passes /api on like it does for the browser.
 */
export function apiBaseUrl() {
  return isNativeApp() ? (import.meta.env.VITE_ANDROID_API_URL ?? '') : ''
}
