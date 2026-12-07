/*
 * Which call links DevFlow accepts (a project's call link, a meeting's own link). The API checks the
 * same rules with the same messages (backend MeetingLinks), against the same table of cases
 * (backend/src/test/resources/meeting-links.json): https links to Google Meet, Microsoft Teams,
 * Zoom or Jitsi only, so nobody can plant a phishing link behind a "Join call" button.
 *
 * The link is read with one pattern, the same on both sides, not with the browser's URL parser
 * (which forgives backslashes and other odd input): https://, a host of letters, digits, dots and
 * dashes, optionally :443, then a path, query or fragment without spaces, backslashes or control
 * characters. No user name ("https://zoom.us@evil.example") and no other port.
 */

export const MEETING_URL_MAX = 2048

// [^ \\\u0000-\u001f\u007f] is Java's [^\s\\\p{Cntrl}]: no space, backslash or control character.
// eslint-disable-next-line no-control-regex
const LINK = /^https:\/\/([a-z0-9.-]+)(?::443)?(?:[/?#][^ \\\u0000-\u001f\u007f]*)?$/i

const HOSTS = {
  'meet.google.com': 'Google Meet',
  'teams.microsoft.com': 'Microsoft Teams',
  'teams.live.com': 'Microsoft Teams',
  'zoom.us': 'Zoom',
  'meet.jit.si': 'Jitsi',
}
const ZOOM_SUBDOMAINS = '.zoom.us'

export const LINK_MESSAGES = {
  tooLong: `Keep the link under ${MEETING_URL_MAX} characters.`,
  notALink: 'Enter a full link, starting with https://',
  unknownService: 'Use a Google Meet, Microsoft Teams, Zoom or Jitsi link.',
}

function hostOf(url) {
  const match = LINK.exec(url)
  return match ? match[1].toLowerCase() : null
}

function serviceOf(host) {
  if (HOSTS[host]) return HOSTS[host]
  if (!host.endsWith(ZOOM_SUBDOMAINS)) return null
  const subdomain = host.slice(0, -ZOOM_SUBDOMAINS.length)
  const ok =
    subdomain !== '' &&
    !subdomain.startsWith('.') &&
    !subdomain.endsWith('.') &&
    !subdomain.includes('..') &&
    !subdomain.startsWith('-')
  return ok ? 'Zoom' : null
}

/** Why this (trimmed, non-empty) link can't be used, or '' if it can. */
export function checkMeetingLink(url) {
  if (url.length > MEETING_URL_MAX) return LINK_MESSAGES.tooLong
  const host = hostOf(url)
  if (!host) return LINK_MESSAGES.notALink
  return serviceOf(host) ? '' : LINK_MESSAGES.unknownService
}

/** True for a link that may be put in an href (checked again here: it comes from the API). */
export function isSafeMeetingLink(url) {
  return typeof url === 'string' && url !== '' && checkMeetingLink(url) === ''
}

/** "Google Meet", "Microsoft Teams", "Zoom", "Jitsi"; '' for a link that isn't allowed. */
export function meetingProvider(url) {
  if (!isSafeMeetingLink(url)) return ''
  return serviceOf(hostOf(url)) ?? ''
}

/**
 * DevFlow Bot's link to a meeting's minutes (MeetingMinutesService): a page of DevFlow,
 * /meetings/<KEY>?meeting=<id>&minutes=<yyyy-mm-dd>, and nothing else.
 */
const MINUTES_LINK = /^\/meetings\/[A-Z][A-Z0-9]{0,9}\?meeting=[A-Za-z0-9-]{1,40}&minutes=\d{4}-\d{2}-\d{2}$/

export function isMinutesLink(url) {
  return typeof url === 'string' && MINUTES_LINK.test(url)
}
