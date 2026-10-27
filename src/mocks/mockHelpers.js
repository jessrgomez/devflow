/*
 * MOCK DATA HELPERS (Phase 1 only).
 * Nothing in src/mocks talks to a server. Components must not import
 * from this folder; they go through src/services, which is the only
 * layer that will change when the Spring Boot API is connected.
 */

const MINUTE = 60 * 1000
const HOUR = 60 * MINUTE

/*
 * Mock dates are generated relative to "now" so the dashboard always
 * looks current. Due dates use the "YYYY-MM-DD" format a Java LocalDate
 * serializes to; timestamps use full ISO strings like an Instant does.
 */
export function dateFromToday(days) {
  const date = new Date()
  date.setDate(date.getDate() + days)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

export function minutesAgo(minutes) {
  return new Date(Date.now() - minutes * MINUTE).toISOString()
}

export function hoursAgo(hours) {
  return new Date(Date.now() - hours * HOUR).toISOString()
}

/*
 * Evidence files are kept in browser memory (a blob: URL) until there is a
 * file store. The backend will return a download URL in the same `url` field.
 */
export function mockStoredFile({ name, contentType, content }) {
  const blob = content instanceof Blob ? content : new Blob([content], { type: contentType })
  return {
    type: 'file',
    name,
    contentType: contentType || 'application/octet-stream',
    size: blob.size,
    url: URL.createObjectURL(blob),
  }
}

/** A simple drawn "screenshot" for seed evidence, so the demo has an image to open. */
export function mockScreenshotSvg({ heading, message }) {
  return `<svg xmlns="http://www.w3.org/2000/svg" width="800" height="500" viewBox="0 0 800 500">
  <rect width="800" height="500" fill="#f4f6f9"/>
  <rect width="800" height="40" fill="#dde2ea"/>
  <circle cx="24" cy="20" r="6" fill="#f97066"/><circle cx="44" cy="20" r="6" fill="#fdb022"/><circle cx="64" cy="20" r="6" fill="#32d583"/>
  <rect x="96" y="10" width="560" height="20" rx="10" fill="#fff"/>
  <rect x="160" y="96" width="480" height="300" rx="12" fill="#fff" stroke="#dde2ea"/>
  <text x="192" y="148" font-family="sans-serif" font-size="22" font-weight="600" fill="#101828">${heading}</text>
  <rect x="192" y="176" width="416" height="56" rx="8" fill="#fdecec"/>
  <text x="208" y="210" font-family="sans-serif" font-size="15" fill="#b42318">${message}</text>
  <rect x="192" y="320" width="416" height="44" rx="8" fill="#98a2b3"/>
  <text x="400" y="348" font-family="sans-serif" font-size="16" fill="#fff" text-anchor="middle">Pay now</text>
</svg>`
}

/*
 * DEV-ONLY preview switch for loading and error states. Add one to the URL:
 *   ?mock=loading     page data never arrives (loading state stays visible)
 *   ?mock=error       page data fails to load (error state + retry)
 *   ?mock=save-error  creating or updating fails (form/board error handling)
 * It is ignored in production builds.
 */
function getDevScenario() {
  if (!import.meta.env.DEV) return null
  return new URLSearchParams(window.location.search).get('mock')
}

/**
 * Returns mock data the same way an HTTP call would: as a Promise of a
 * fresh copy (so callers can't accidentally mutate the shared mock arrays).
 * There is no artificial delay; the dev scenario switch above is the only
 * way to simulate a slow or failing request.
 */
export function mockResponse(buildData, { scenarioAware = false } = {}) {
  const scenario = scenarioAware ? getDevScenario() : null

  if (scenario === 'loading') {
    return new Promise(() => {}) // never resolves, so the loading state stays visible
  }
  if (scenario === 'error') {
    return Promise.reject(new Error('Simulated request failure (dev preview: ?mock=error)'))
  }
  // Wrapping in a Promise turns errors thrown by buildData into a rejection,
  // which is how a failed HTTP request will behave too.
  return new Promise((resolve) => resolve(structuredClone(buildData())))
}

/**
 * Same idea as mockResponse, for create/update calls: runs the change against
 * the in-memory mock database and resolves with a copy of the saved record.
 */
export function mockWrite(performWrite) {
  if (getDevScenario() === 'save-error') {
    return Promise.reject(
      new Error('The changes could not be saved (dev preview: ?mock=save-error).'),
    )
  }
  return new Promise((resolve) => resolve(structuredClone(performWrite())))
}
