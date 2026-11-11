import { describe, expect, it } from 'vitest'
import { isApiLink } from './nativeApp.js'

// Just enough of a DOM element for isApiLink: closest() finds the link it's in.
const inLink = (href) => ({ closest: () => (href === null ? null : { getAttribute: () => href }) })
const page = new URL('http://10.0.2.2:5173/qa/WEB')

describe('Android app: which links it keeps out of its only window', () => {
  it('stops links to files on this server (evidence, bug attachments)', () => {
    expect(isApiLink(inLink('/api/evidence/ev-1/content'), page)).toBe(true)
    expect(isApiLink(inLink('http://10.0.2.2:5173/api/bug-attachments/ba-1/content'), page)).toBe(true)
  })

  it('with the pages built into the app: also files on the API’s address', () => {
    const builtIn = new URL('https://localhost/qa/WEB')
    expect(isApiLink(inLink('http://10.0.2.2:8080/api/evidence/ev-1/content'), builtIn, 'http://10.0.2.2:8080')).toBe(true)
    expect(isApiLink(inLink('http://10.0.2.2:8080/issues/WEB-145'), builtIn, 'http://10.0.2.2:8080')).toBe(false)
    expect(isApiLink(inLink('https://evil.example/api/evidence/ev-1/content'), builtIn, 'http://10.0.2.2:8080')).toBe(false)
  })

  it('leaves pages of the app, other sites and non-links alone', () => {
    expect(isApiLink(inLink('/issues/WEB-145'), page)).toBe(false)
    expect(isApiLink(inLink('https://github.com/acme/portal/pull/1'), page)).toBe(false)
    expect(isApiLink(inLink('https://evil.example/api/evidence/ev-1/content'), page)).toBe(false)
    expect(isApiLink(inLink(null), page)).toBe(false)
    expect(isApiLink(null, page)).toBe(false)
  })
})
