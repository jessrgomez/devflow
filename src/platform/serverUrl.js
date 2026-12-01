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

/**
 * Names that never belong to a public server: local, private-network and reserved ones. (.invalid
 * isn't here: it never resolves, so the release pipeline test uses it for an app that reaches nothing.)
 */
const LOCAL_NAMES = /(^|\.)(localhost|local|internal|intranet|lan|home|corp|private|home\.arpa|test|example)$/

/**
 * A host the production app may use (`new URL(...).hostname`): a public name with a dot in it, or a
 * public IPv4 address. Not this computer, a private, shared, link-local, multicast or reserved address,
 * a single-label or local name, or any IPv6 literal (a production server has a name; its certificate
 * is for that name).
 */
export function isPublicHost(hostname) {
  const host = String(hostname ?? '').toLowerCase().replace(/\.$/, '')
  if (!host || host.startsWith('[') || host.includes(':')) return false
  const ipv4 = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(host)
  if (ipv4) {
    const [a, b] = ipv4.slice(1).map(Number)
    return !(
      a === 0 || a === 10 || a === 127 || a >= 224 || // this network, private, loopback, multicast/reserved
      (a === 100 && b >= 64 && b <= 127) || // shared (carrier-grade NAT)
      (a === 169 && b === 254) || // link-local
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && (b === 168 || b === 0)) ||
      (a === 198 && (b === 18 || b === 19)) // benchmarking
    )
  }
  return host.includes('.') && !LOCAL_NAMES.test(host)
}

/**
 * Android builds by environment: their own pages folder, whether the server must be given, and
 * whether it must be a public https:// one.
 */
const ANDROID_BUILDS = {
  // npm run android:sync: the local build, as before Step 12 (no label, no server check).
  '': { webDir: 'dist-android', needsUrl: false },
  dev: { webDir: 'dist-android-dev', needsUrl: false },
  uat: { webDir: 'dist-android-uat', needsUrl: true },
  // npm run android:release (scripts/build-android-release.mjs): the production app. No default, no
  // development address, no plain http: it can only reach the server it was built for.
  prod: { webDir: 'dist-android-prod', needsUrl: true, publicHttps: true },
}

export const EMULATOR_API_URL = 'http://10.0.2.2:8080'

/**
 * The Android build's settings from its variables (process.env): DEVFLOW_ENV (dev, uat, prod, or
 * unset), DEVFLOW_ANDROID_API_URL, DEVFLOW_DEMO, DEVFLOW_APP_URL. Throws a readable error for a build
 * that could reach the wrong server: an unknown environment, the UAT or production app without its
 * server (they never fall back to another), the production app with a development or plain-http
 * address or a development server's pages, the demo and an environment at once.
 */
export function androidBuildSettings(variables) {
  const environment = String(variables.DEVFLOW_ENV ?? '').trim()
  if (!Object.hasOwn(ANDROID_BUILDS, environment)) {
    throw new Error(`DEVFLOW_ENV must be dev, uat or prod (or unset for the local build), not "${environment}".`)
  }
  if (environment && variables.DEVFLOW_DEMO === '1') {
    throw new Error('DEVFLOW_DEMO=1 and DEVFLOW_ENV can’t be used together: the demo has no server.')
  }
  const { webDir, needsUrl, publicHttps } = ANDROID_BUILDS[environment]
  const given = String(variables.DEVFLOW_ANDROID_API_URL ?? '').trim()
  const app = environment === 'prod' ? 'production' : environment.toUpperCase()
  if (needsUrl && !given) {
    throw new Error(`The ${app} app needs DEVFLOW_ANDROID_API_URL, its server’s address. ` +
      'It never falls back to another server.')
  }
  const apiUrl = checkServerUrl('DEVFLOW_ANDROID_API_URL', given || EMULATOR_API_URL)
  if (publicHttps) {
    const { protocol, hostname } = new URL(apiUrl)
    if (protocol !== 'https:' || !isPublicHost(hostname)) {
      throw new Error(`The ${app} app’s server must be a public https:// address, not ${apiUrl}.`)
    }
    if (String(variables.DEVFLOW_APP_URL ?? '').trim()) {
      throw new Error(`The ${app} app has its pages built in: unset DEVFLOW_APP_URL (a development server).`)
    }
  }
  return { environment, webDir, apiUrl }
}
