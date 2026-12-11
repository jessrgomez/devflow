import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, onForbidden, onUnauthorized, useTokenAuth } from './http.js'

function jsonResponse(status, body) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/problem+json' } })
}

describe('http', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('window', { location: { search: '' } })
    vi.stubGlobal('document', { cookie: 'other=1; XSRF-TOKEN=abc%3D123' })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    onUnauthorized(null)
  })

  it('sends JSON with the CSRF token on changes, same-origin', async () => {
    fetchMock.mockResolvedValue(jsonResponse(200, { id: 't-1' }))
    await expect(api.patch('/tasks/t-1', { body: { status: 'done' } })).resolves.toEqual({ id: 't-1' })

    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/tasks/t-1')
    expect(init.method).toBe('PATCH')
    expect(init.credentials).toBe('same-origin')
    expect(init.headers['X-XSRF-TOKEN']).toBe('abc=123')
    expect(init.headers['Content-Type']).toBe('application/json')
    expect(init.body).toBe('{"status":"done"}')
  })

  it('sends no CSRF header on reads', async () => {
    fetchMock.mockResolvedValue(jsonResponse(200, []))
    await api.get('/projects')
    expect(fetchMock.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBeUndefined()
  })

  it('sends a FormData as multipart, letting the browser set the boundary', async () => {
    fetchMock.mockResolvedValue(jsonResponse(201, {}))
    const form = new FormData()
    form.append('result', '{}')
    await api.post('/test-cases/tc-1/results', { body: form })
    const init = fetchMock.mock.calls[0][1]
    expect(init.body).toBe(form)
    expect(init.headers['Content-Type']).toBeUndefined()
  })

  it('turns problem details into an ApiError with the field errors', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse(400, { detail: 'Enter a title.', errors: { title: 'Enter a title.' } }),
    )
    const error = await api.post('/projects/p-web/tasks', { body: {} }).catch((err) => err)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.message).toBe('Enter a title.')
    expect(error.status).toBe(400)
    expect(error.errors).toEqual({ title: 'Enter a title.' })
  })

  it('reports a 401 to the session handler, unless asked not to', async () => {
    const handler = vi.fn()
    onUnauthorized(handler)
    fetchMock.mockResolvedValue(jsonResponse(401, { detail: 'Sign in to continue.' }))

    await api.get('/projects').catch(() => {})
    expect(handler).toHaveBeenCalledTimes(1)
    await api.post('/auth/login', { body: {}, quietUnauthorized: true }).catch(() => {})
    expect(handler).toHaveBeenCalledTimes(1)
  })

  it('reports a 403 to the access handler, so permissions can be loaded again', async () => {
    const handler = vi.fn()
    onForbidden(handler)
    fetchMock.mockResolvedValue(jsonResponse(403, { detail: 'You’re not a member of this project.' }))

    const error = await api.post('/projects/p-web/tasks', { body: {} }).catch((err) => err)
    expect(error.status).toBe(403)
    expect(error.message).toBe('You’re not a member of this project.')
    expect(handler).toHaveBeenCalledWith(error)
    onForbidden(null)
  })

  it('explains when the server can’t be reached, worded by whether the device has a network (Step 9)', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    const error = await api.get('/projects').catch((err) => err)
    expect(error.status).toBe(0)
    expect(error.message).toBe('DevFlow can’t reach the server right now. Try again in a moment.')
    expect(error.message).not.toMatch(/backend/)

    vi.stubGlobal('navigator', { onLine: false })
    const offline = await api.get('/projects').catch((err) => err)
    expect(offline).toMatchObject({ status: 0, message: 'No internet connection. Check your connection and try again.' })
  })

  it('says a request took too long, and never shows a status code for an answer without its own message', async () => {
    fetchMock.mockRejectedValue(Object.assign(new Error('timed out'), { name: 'TimeoutError' }))
    expect(await api.get('/projects').catch((err) => err)).toMatchObject({
      status: 0,
      code: 'timeout',
      message: 'DevFlow’s server took too long to answer. Try again.',
    })
    const bare = (status) => {
      fetchMock.mockResolvedValue(new Response('', { status }))
      return api.get('/projects/p-gone').catch((err) => err)
    }
    expect((await bare(404)).message).toBe('This item wasn’t found. It may have been deleted or moved.')
    expect((await bare(500)).message).toBe('DevFlow can’t reach the server right now. Try again in a moment.')
    expect((await bare(418)).message).toBe('Something went wrong. Try again.')
    // The server's own explanation still wins.
    fetchMock.mockResolvedValue(jsonResponse(404, { detail: 'Meeting not found.' }))
    expect((await api.get('/meetings/x').catch((err) => err)).message).toBe('Meeting not found.')
  })

  it('returns null for 204 No Content (e.g. no sprint running)', async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }))
    await expect(api.get('/projects/p-fld/sprints/current')).resolves.toBeNull()
  })

  // ---------- Sending changes made offline (Android app, Step 8) ----------

  it('sends extra headers (Idempotency-Key, If-Match) with a change', async () => {
    fetchMock.mockResolvedValue(jsonResponse(200, { id: 't-1' }))
    await api.patch('/tasks/t-1', { body: { title: 'A' }, headers: { 'Idempotency-Key': 'op-1', 'If-Match': '"3"' } })
    const { headers } = fetchMock.mock.calls[0][1]
    expect(headers['Idempotency-Key']).toBe('op-1')
    expect(headers['If-Match']).toBe('"3"')
    expect(headers.Accept).toBe('application/json')
  })

  it('keeps the server’s code, the record as it is now, and Retry-After on an error', async () => {
    const body = { detail: 'Changed meanwhile.', code: 'version_conflict', current: { id: 't-1', version: 4 } }
    fetchMock.mockResolvedValue(new Response(JSON.stringify(body), {
      status: 409,
      headers: { 'Content-Type': 'application/problem+json', 'Retry-After': '7' },
    }))
    const error = await api.patch('/tasks/t-1', { body: {} }).catch((e) => e)
    expect(error).toMatchObject({ status: 409, code: 'version_conflict', current: { id: 't-1', version: 4 }, retryAfter: 7 })
  })

  it('gives up after timeoutMs, as no answer (status 0, code timeout)', async () => {
    fetchMock.mockRejectedValue(Object.assign(new Error('timed out'), { name: 'TimeoutError' }))
    await expect(api.post('/tasks', { body: {}, timeoutMs: 10 })).rejects.toMatchObject({ status: 0, code: 'timeout' })
    expect(fetchMock.mock.calls[0][1].signal).toBeInstanceOf(AbortSignal)
  })

  it('after a 401, resends a request that must stay with one person only while it’s still theirs', async () => {
    const renew = vi.fn(async () => true)
    const unauthorized = vi.fn()
    onUnauthorized(unauthorized)
    useTokenAuth({ baseUrl: 'https://api.acme.com', accessToken: async () => 'token-a', renew })
    try {
      // Someone else signed in while the request was out: not sent again, and not their 401.
      fetchMock.mockResolvedValue(jsonResponse(401, { code: 'unauthorized' }))
      await expect(api.post('/tasks', { body: {}, stillCurrent: () => false })).rejects.toMatchObject({ status: 0, code: 'not_current' })
      expect(renew).not.toHaveBeenCalled()
      expect(unauthorized).not.toHaveBeenCalled()

      // Changed during the renewal: dropped too.
      let current = true
      renew.mockImplementation(async () => {
        current = false
        return true
      })
      await expect(api.post('/tasks', { body: {}, stillCurrent: () => current })).rejects.toMatchObject({ code: 'not_current' })
      expect(fetchMock).toHaveBeenCalledTimes(2) // never resent
    } finally {
      useTokenAuth(null)
    }
  })

  it('with requireJson, a success that isn’t the API’s JSON (a Wi-Fi sign-in page) counts as no answer', async () => {
    const html = () => new Response('<html>Sign in to the Wi-Fi</html>', { status: 200, headers: { 'Content-Type': 'text/html' } })
    fetchMock.mockResolvedValue(html())
    await expect(api.post('/tasks', { body: {}, requireJson: true })).rejects.toMatchObject({ status: 0, code: 'malformed_response' })
    fetchMock.mockResolvedValue(html())
    await expect(api.get('/projects')).resolves.toBeNull() // unchanged without it
  })
})
