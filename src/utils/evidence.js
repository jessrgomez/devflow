/*
 * Helpers for test result evidence: attached files and pasted links.
 * Evidence item shape: { id, type: 'file' | 'link', name, url, contentType?, size? }
 */

const SIZE_UNITS = ['KB', 'MB', 'GB']

/** 812 B, 4.2 KB, 12 MB */
export function formatFileSize(bytes) {
  if (bytes < 1024) return `${bytes} B`
  let value = bytes / 1024
  let unit = 0
  while (value >= 1024 && unit < SIZE_UNITS.length - 1) {
    value /= 1024
    unit += 1
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${SIZE_UNITS[unit]}`
}

export function fileExtension(name) {
  const dot = name.lastIndexOf('.')
  return dot === -1 ? '' : name.slice(dot + 1).toLowerCase()
}

/** Images get a thumbnail; other evidence is shown as a chip. */
export function isImageEvidence(item) {
  return item.type === 'file' && Boolean(item.contentType?.startsWith('image/'))
}

/** "ci.example.com/runs/4821" as the label for a pasted link. */
export function describeLink(href) {
  const url = new URL(href)
  const path = url.pathname === '/' ? '' : url.pathname
  return `${url.hostname}${path}`.slice(0, 80)
}

/*
 * Evidence URLs come from users, so only these schemes are ever put in an
 * href (never javascript: or data:). blob: is how the mock database stores
 * files until the backend returns real download URLs.
 */
const SAFE_PROTOCOLS = { link: ['http:', 'https:'], file: ['http:', 'https:', 'blob:'] }

export function isSafeEvidenceUrl(item) {
  try {
    return (SAFE_PROTOCOLS[item.type] ?? []).includes(new URL(item.url).protocol)
  } catch {
    return false
  }
}
