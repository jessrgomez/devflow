/*
 * Where this copy of DevFlow runs. Kept free of imports so services can ask without pulling in stores.
 */

/**
 * True inside the Android app: Capacitor's native bridge, which the app adds to the page before it
 * loads, defines window.Capacitor. Checked without importing @capacitor/core, so the web bundle
 * doesn't grow.
 */
export function isNativeApp() {
  return typeof window !== 'undefined' && window.Capacitor?.isNativePlatform?.() === true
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
