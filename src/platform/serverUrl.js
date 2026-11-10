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
