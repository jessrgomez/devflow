/*
 * Checks the server addresses built into the Android app (capacitor.config.js, vite.config.js):
 * https://, or plain http:// for a development address only (this computer, the emulator's view of
 * it, a private network). Release builds refuse plain http anyway (network_security_config.xml).
 * No imports: the Capacitor CLI and Vite load this from Node.
 */

/** The address without a trailing slash; throws a readable error for anything else. */
export function checkServerUrl(name, value) {
  const url = String(value ?? '').trim().replace(/\/+$/, '')
  let parsed
  try {
    parsed = new URL(url)
  } catch {
    throw new Error(`${name} isn't a valid address: ${url}`)
  }
  if (parsed.pathname !== '/' || parsed.search || parsed.hash || parsed.username || parsed.password) {
    throw new Error(`${name} must be just the server's address, like https://devflow.example.com: ${url}`)
  }
  if (parsed.protocol === 'https:') return url
  if (parsed.protocol === 'http:' && isDevelopmentHost(parsed.hostname)) return url
  throw new Error(`${name} must be https:// (plain http only for development addresses): ${url}`)
}

/** This computer, the emulator's view of it (10.0.2.2), or a private IPv4 address. */
export function isDevelopmentHost(host) {
  if (host === 'localhost') return true
  if (!/^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(host)) return false
  return /^127\./.test(host) || /^10\./.test(host) || /^192\.168\./.test(host) || /^172\.(1[6-9]|2\d|3[01])\./.test(host)
}

/** Android builds by environment: their own pages folder, and whether the server must be given. */
const ANDROID_BUILDS = {
  // npm run android:sync: the local build, as before Step 12 (no label, no server check).
  '': { webDir: 'dist-android', needsUrl: false },
  dev: { webDir: 'dist-android-dev', needsUrl: false },
  uat: { webDir: 'dist-android-uat', needsUrl: true },
}

export const EMULATOR_API_URL = 'http://10.0.2.2:8080'

/**
 * The Android build's settings from its variables (process.env): DEVFLOW_ENV (dev, uat, or unset),
 * DEVFLOW_ANDROID_API_URL, DEVFLOW_DEMO. Throws a readable error for a build that could reach the
 * wrong server: an unknown environment, the UAT app without its server (it never falls back to
 * another), the demo and an environment at once.
 */
export function androidBuildSettings(variables) {
  const environment = String(variables.DEVFLOW_ENV ?? '').trim()
  if (!Object.hasOwn(ANDROID_BUILDS, environment)) {
    throw new Error(`DEVFLOW_ENV must be dev or uat (or unset for the local build), not "${environment}"` +
      (environment === 'prod' ? ': production builds are not made yet.' : '.'))
  }
  if (environment && variables.DEVFLOW_DEMO === '1') {
    throw new Error('DEVFLOW_DEMO=1 and DEVFLOW_ENV can’t be used together: the demo has no server.')
  }
  const { webDir, needsUrl } = ANDROID_BUILDS[environment]
  const given = String(variables.DEVFLOW_ANDROID_API_URL ?? '').trim()
  if (needsUrl && !given) {
    throw new Error(`The ${environment.toUpperCase()} app needs DEVFLOW_ANDROID_API_URL, its server’s address. ` +
      'It never falls back to another server.')
  }
  return { environment, webDir, apiUrl: checkServerUrl('DEVFLOW_ANDROID_API_URL', given || EMULATOR_API_URL) }
}
