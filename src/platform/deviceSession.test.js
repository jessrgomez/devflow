import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, onUnauthorized, useTokenAuth } from '@/services/http.js'
import { createDeviceSession, deviceName } from './deviceSession.js'

const API = 'http://10.0.2.2:8080'
const SESSION = { authenticated: true, user: { id: 'u-1' }, permissions: ['projects.view'] }

function json(status, body) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

/** Stands in for the secure storage plugin. */
function fakeStorage(initial = {}) {
  const items = new Map(Object.entries(initial))
  return {
    items,
    getItem: async (key) => items.get(key) ?? null,
    setItem: async (key, value) => void items.set(key, value),
    removeItem: async (key) => void items.delete(key),
  }
}

describe('Android app sign-in (device tokens)', () => {
  let storage
  let fetchMock
  let clock
  let session
  let tokenNumber

  const tokens = () => {
    tokenNumber += 1
    return { accessToken: `dfa_${tokenNumber}`, refreshToken: `dfr_${tokenNumber}`, expiresIn: 900 }
  }
  const calls = (path) => fetchMock.mock.calls.filter(([url]) => url === `${API}/api${path}`)
  const stored = () => JSON.parse(storage.items.get('signIn') ?? 'null')

  function serve(routes) {
    fetchMock.mockImplementation(async (url, init) => {
      const path = url.replace(`${API}/api`, '')
      const route = routes[`${init.method} ${path}`]
      if (!route) throw new Error(`unexpected ${init.method} ${url}`)
      return route(init)
    })
  }

  beforeEach(() => {
    tokenNumber = 0
    clock = 1_000_000
    storage = fakeStorage()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('window', { location: { search: '', href: 'https://localhost/' } })
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=should-not-be-sent' })
    session = createDeviceSession({
      baseUrl: API,
      storage: async () => storage,
      fetch: (...args) => fetchMock(...args),
      now: () => clock,
      userAgent: 'Mozilla/5.0 (Linux; Android 16; Pixel 8 Build/BP2A; wv) AppleWebKit/537.36',
    })
    useTokenAuth({ baseUrl: API, accessToken: session.accessToken, renew: session.renew })
  })

  afterEach(() => {
    useTokenAuth(null)
    onUnauthorized(null)
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('signs in with the phone\'s name and keeps only the refresh token, in secure storage', async () => {
    serve({ 'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }) })
    await expect(session.signIn('alex@devflow.example', 'pw')).resolves.toEqual(SESSION)

    const [, init] = fetchMock.mock.calls[0]
    expect(JSON.parse(init.body)).toEqual({ email: 'alex@devflow.example', password: 'pw', deviceName: 'Pixel 8' })
    expect(init.credentials).toBe('omit')
    expect(init.headers.Authorization).toBeUndefined()
    expect(init.headers['X-XSRF-TOKEN']).toBeUndefined()
    expect(stored()).toEqual({ server: API, refreshToken: 'dfr_1' })
    expect([...storage.items.values()].join()).not.toContain('dfa_1') // the access token stays in memory
  })

  it('a server of another environment gets no password and keeps the phone’s sign-in as it was', async () => {
    storage.items.set('signIn', JSON.stringify({ server: API, refreshToken: 'dfr_before' }))
    const refused = new ApiError('This is the DevFlow UAT app…', { status: 421, code: 'environment_mismatch' })
    const checked = createDeviceSession({
      baseUrl: API,
      storage: async () => storage,
      fetch: (...args) => fetchMock(...args),
      verifyServer: async () => {
        throw refused
      },
    })
    await expect(checked.signIn('alex@devflow.example', 'pw')).rejects.toBe(refused)
    expect(fetchMock).not.toHaveBeenCalled()
    expect(stored()).toEqual({ server: API, refreshToken: 'dfr_before' })
  })

  it('the wrong environment’s server gets no refresh token either: the phone stays signed in, as if offline', async () => {
    storage.items.set('signIn', JSON.stringify({ server: API, refreshToken: 'dfr_before' }))
    const checked = createDeviceSession({
      baseUrl: API,
      storage: async () => storage,
      fetch: (...args) => fetchMock(...args),
      verifyServer: async () => {
        throw new ApiError('This is the DevFlow UAT app…', { status: 421, code: 'environment_mismatch' })
      },
    })
    const renewing = await checked.renew().catch((e) => e)
    expect([renewing.status, renewing.code]).toEqual([0, 'environment_mismatch'])
    const session = await checked.fetchSession().catch((e) => e)
    expect([session.status, session.code]).toEqual([0, 'environment_mismatch'])
    expect(fetchMock).not.toHaveBeenCalled()
    expect(stored()).toEqual({ server: API, refreshToken: 'dfr_before' })
  })

  it('renewing always asks the server afresh (a 401 may come from a server swapped in meanwhile)', async () => {
    const verifyServer = vi.fn(async () => {})
    const checked = createDeviceSession({ baseUrl: API, storage: async () => storage, fetch: (...args) => fetchMock(...args), verifyServer })
    storage.items.set('signIn', JSON.stringify({ server: API, refreshToken: 'dfr_before' }))
    serve({ 'POST /auth/device/refresh': () => json(200, tokens()) })
    await checked.renew()
    expect(verifyServer).toHaveBeenCalledWith({ fresh: true })
  })

  it('sends the access token with every request, to the API\'s address, without cookies or CSRF', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'PATCH /tasks/t-1': () => json(200, { id: 't-1' }),
    })
    await session.signIn('alex@devflow.example', 'pw')
    await api.patch('/tasks/t-1', { body: { status: 'done' } })
    const [url, init] = calls('/tasks/t-1')[0]
    expect(url).toBe(`${API}/api/tasks/t-1`)
    expect(init.headers.Authorization).toBe('Bearer dfa_1')
    expect(init.headers['X-XSRF-TOKEN']).toBeUndefined()
    expect(init.credentials).toBe('omit')
  })

  it('renews the access token before it runs out, once for requests sent together', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/refresh': () => json(200, tokens()),
      'GET /projects': () => json(200, []),
    })
    await session.signIn('alex@devflow.example', 'pw')
    clock += 15 * 60_000 - 10_000 // 10 s left
    await Promise.all([api.get('/projects'), api.get('/projects'), api.get('/projects')])
    expect(calls('/auth/device/refresh')).toHaveLength(1)
    expect(JSON.parse(calls('/auth/device/refresh')[0][1].body)).toEqual({ refreshToken: 'dfr_1' })
    expect(calls('/projects').map(([, init]) => init.headers.Authorization)).toEqual(Array(3).fill('Bearer dfa_2'))
    expect(stored().refreshToken).toBe('dfr_2')
  })

  it('a request refused with 401 is sent once more with a renewed token', async () => {
    let refused = true
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/refresh': () => json(200, tokens()),
      'GET /projects': () => {
        if (refused) {
          refused = false
          return json(401, { detail: 'Sign in to continue.' })
        }
        return json(200, [{ id: 'p-web' }])
      },
    })
    await session.signIn('alex@devflow.example', 'pw')
    await expect(api.get('/projects')).resolves.toEqual([{ id: 'p-web' }])
    expect(calls('/projects').map(([, init]) => init.headers.Authorization)).toEqual(['Bearer dfa_1', 'Bearer dfa_2'])
  })

  it('a refresh token the server refuses signs the phone out here too', async () => {
    const ended = vi.fn()
    onUnauthorized(ended)
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/refresh': () => json(401, { detail: 'You were signed out.' }),
      'GET /projects': () => json(401, { detail: 'Sign in to continue.' }),
    })
    await session.signIn('alex@devflow.example', 'pw')
    const error = await api.get('/projects').catch((err) => err)
    expect(error.status).toBe(401)
    expect(ended).toHaveBeenCalledOnce()
    expect(storage.items.has('signIn')).toBe(false)
    expect(calls('/projects')).toHaveLength(1) // not retried without a token
    await expect(session.hasSignIn()).resolves.toBe(false)
  })

  it('keeps the sign-in when the server can\'t be reached while renewing', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/refresh': () => Promise.reject(new TypeError('Failed to fetch')),
    })
    await session.signIn('alex@devflow.example', 'pw')
    clock += 20 * 60_000
    const error = await api.get('/projects').catch((err) => err)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(0)
    expect(stored().refreshToken).toBe('dfr_1')
  })

  it('requests refused because another renewal replaced their token are sent again without renewing twice', async () => {
    let current = 'dfa_1'
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/refresh': () => {
        const next = tokens()
        current = next.accessToken
        return json(200, next)
      },
      'GET /projects': (init) => (init.headers.Authorization === `Bearer ${current}` ? json(200, []) : json(401, {})),
    })
    await session.signIn('alex@devflow.example', 'pw')
    // A request sent with dfa_1 is still on its way when another one renews (dfa_2 replaces dfa_1).
    let releaseSlow
    const slowAnswer = new Promise((resolve) => (releaseSlow = resolve))
    const routes = fetchMock.getMockImplementation()
    fetchMock.mockImplementationOnce(async (url, init) => {
      await slowAnswer
      return routes(url, init) // answered after the renewal: 401 for dfa_1
    })
    const slow = api.get('/projects')
    await new Promise((resolve) => setTimeout(resolve, 0))
    await session.renew('dfa_1')
    releaseSlow()
    await expect(slow).resolves.toEqual([])
    expect(calls('/auth/device/refresh')).toHaveLength(1) // not renewed again for the late 401
  })

  it('a Keystore that can’t read the sign-in counts as signed out, and the entry is removed', async () => {
    storage.items.set('signIn', 'x')
    storage.getItem = async () => {
      throw new Error('AEADBadTagException')
    }
    await expect(session.hasSignIn()).resolves.toBe(false)
    expect(storage.items.has('signIn')).toBe(false)
  })

  it('a sign-in that can’t be stored is undone on the server and explained', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/logout': () => json(204),
    })
    storage.setItem = async () => {
      throw new Error('KeyStoreException')
    }
    const error = await session.signIn('alex@devflow.example', 'pw').catch((err) => err)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.message).toMatch(/couldn.t keep you signed in/)
    await vi.waitFor(() => expect(calls('/auth/device/logout')).toHaveLength(1))
    expect(JSON.parse(calls('/auth/device/logout')[0][1].body)).toEqual({ refreshToken: 'dfr_1' })
    await expect(session.accessToken()).resolves.toBeNull()
  })

  it('signing in again ends the sign-in the phone had before on the server', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/logout': () => json(204),
    })
    await session.signIn('alex@devflow.example', 'pw')
    await session.signIn('sofia@devflow.example', 'pw')
    await vi.waitFor(() => expect(calls('/auth/device/logout')).toHaveLength(1))
    expect(JSON.parse(calls('/auth/device/logout')[0][1].body)).toEqual({ refreshToken: 'dfr_1' })
    expect(stored().refreshToken).toBe('dfr_2')
  })

  it('a renewal still on its way when the person signs in again doesn’t overwrite the new sign-in', async () => {
    storage.items.set('signIn', JSON.stringify({ server: API, refreshToken: 'dfr_old' }))
    let answerRefresh
    serve({
      'POST /auth/device/refresh': () => new Promise((resolve) => (answerRefresh = resolve)),
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/logout': () => json(204),
    })
    const renewal = session.renew()
    await vi.waitFor(() => expect(answerRefresh).toBeDefined())
    await session.signIn('sofia@devflow.example', 'pw')
    answerRefresh(json(200, { accessToken: 'dfa_stale', refreshToken: 'dfr_stale', expiresIn: 900 }))
    await renewal
    expect(stored().refreshToken).toBe('dfr_1')
    await expect(session.accessToken()).resolves.toBe('dfa_1')
  })

  it('without a kept sign-in the session is signed out, without asking the server', async () => {
    await expect(session.fetchSession()).resolves.toEqual({ authenticated: false, user: null, permissions: [] })
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('reads the session with the kept sign-in, and treats a refused one as signed out', async () => {
    storage.items.set('signIn', JSON.stringify({ server: API, refreshToken: 'dfr_kept' }))
    serve({
      'POST /auth/device/refresh': () => json(200, tokens()),
      'GET /auth/session': () => json(200, SESSION),
    })
    await expect(session.fetchSession()).resolves.toEqual(SESSION)

    serve({ 'GET /auth/session': () => json(401, {}), 'POST /auth/device/refresh': () => json(401, {}) })
    clock += 20 * 60_000
    await expect(session.fetchSession()).resolves.toMatchObject({ authenticated: false })
    expect(storage.items.has('signIn')).toBe(false)
  })

  it('a damaged or another server\'s stored sign-in counts as signed out and is removed', async () => {
    storage.items.set('signIn', '{not json')
    await expect(session.hasSignIn()).resolves.toBe(false)
    expect(storage.items.has('signIn')).toBe(false)
    storage.items.set('signIn', JSON.stringify({ server: 'https://other.example', refreshToken: 'dfr_x' }))
    await expect(session.hasSignIn()).resolves.toBe(false)
    expect(storage.items.has('signIn')).toBe(false)
  })

  it('signing out tells the server and forgets the tokens, even offline', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/logout': () => json(204),
    })
    await session.signIn('alex@devflow.example', 'pw')
    await session.signOut()
    expect(JSON.parse(calls('/auth/device/logout')[0][1].body)).toEqual({ refreshToken: 'dfr_1' })
    expect(storage.items.has('signIn')).toBe(false)
    await expect(session.accessToken()).resolves.toBeNull()

    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/logout': () => Promise.reject(new TypeError('Failed to fetch')),
    })
    await session.signIn('alex@devflow.example', 'pw')
    await session.signOut()
    expect(storage.items.has('signIn')).toBe(false)
  })

  it('opens live updates with a one-time ticket on the API\'s address', async () => {
    serve({
      'POST /auth/device/login': () => json(200, { ...tokens(), session: SESSION }),
      'POST /auth/device/live-ticket': () => json(200, { ticket: 'a/b+c', expiresIn: 30 }),
    })
    await session.signIn('alex@devflow.example', 'pw')
    await expect(session.liveAddress()).resolves.toBe('ws://10.0.2.2:8080/api/live?ticket=a%2Fb%2Bc')
    expect(calls('/auth/device/live-ticket')[0][1].headers.Authorization).toBe('Bearer dfa_1')
  })
})

describe('the phone\'s name', () => {
  it('is the model from the user agent, or a plain name', () => {
    expect(deviceName('Mozilla/5.0 (Linux; Android 16; Pixel 8 Build/BP2A.250605; wv) AppleWebKit')).toBe('Pixel 8')
    expect(deviceName('Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit')).toBe('SM-S918B')
    expect(deviceName('Mozilla/5.0 (Linux; Android 10; K) AppleWebKit')).toBe('Android device') // reduced user agent
    expect(deviceName('')).toBe('Android device')
  })
})
