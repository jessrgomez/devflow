import { describe, expect, it, vi } from 'vitest'
import { environmentInfo } from '@/config/environment.js'
import { ApiError } from '@/services/http.js'
import { ENVIRONMENT_MISMATCH, createServerCheck, environmentMismatchMessage } from './serverIdentity.js'

const API = 'http://10.0.2.2:8081'

function answer(status, body) {
  return new Response(body === undefined ? 'not json' : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('which environment a build is for', () => {
  it('knows the DEV and UAT apps and the builds without one', () => {
    expect(environmentInfo('uat', { version: '1.0.0-uat', commit: 'abc1234' })).toEqual({
      name: 'uat',
      label: 'UAT',
      appName: 'DevFlow UAT',
      version: '1.0.0-uat',
      commit: 'abc1234',
    })
    expect(environmentInfo('dev').label).toBe('DEV')
    expect(environmentInfo('').label).toBe('')
    expect(environmentInfo(undefined).name).toBe('')
  })

  it('the production app: plain "DevFlow", no label, but a name the server check uses', () => {
    expect(environmentInfo('prod')).toMatchObject({ name: 'prod', label: '', appName: 'DevFlow' })
  })

  it('refuses a name it doesn’t know instead of guessing', () => {
    expect(() => environmentInfo('production')).toThrow('Unknown DevFlow environment')
    expect(() => environmentInfo('staging')).toThrow('Unknown DevFlow environment')
  })
})

describe('server check (production app)', () => {
  it('only a server that says it is production', async () => {
    const check = (environment) =>
      createServerCheck({ baseUrl: 'https://devflow.example.com', expected: 'prod', fetch: async () => answer(200, { status: 'up', environment }) })()
    await expect(check('prod')).resolves.toBeUndefined()
    for (const other of ['uat', 'dev', 'test', undefined]) {
      await expect(check(other)).rejects.toMatchObject({ status: 421, code: ENVIRONMENT_MISMATCH })
    }
  })
})

describe('server check (DEV and UAT apps)', () => {
  it('lets the app through when the server is its environment', async () => {
    const fetch = vi.fn(async () => answer(200, { status: 'up', environment: 'uat' }))
    await createServerCheck({ baseUrl: API, expected: 'uat', fetch })()
    expect(fetch).toHaveBeenCalledWith(`${API}/api/health`, expect.objectContaining({ credentials: 'omit' }))
  })

  it('a database that is down is still the right server (the sign-in says the rest)', async () => {
    const fetch = async () => answer(503, { status: 'down', environment: 'uat' })
    await expect(createServerCheck({ baseUrl: API, expected: 'uat', fetch })()).resolves.toBeUndefined()
  })

  it.each([
    ['a DEV server', { environment: 'dev' }, 'dev'],
    ['a production server', { environment: 'prod' }, 'prod'],
    ['an older server that doesn’t say', { status: 'up' }, ''],
  ])('refuses %s', async (_, body, actual) => {
    const fetch = async () => answer(200, body)
    const error = await createServerCheck({ baseUrl: API, expected: 'uat', fetch })().catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(421)
    expect(error.code).toBe(ENVIRONMENT_MISMATCH)
    expect(error.message).toBe(environmentMismatchMessage('uat', actual))
    expect(error.message).not.toContain('10.0.2.2')
  })

  it('no answer, or a proxy answering for it, is "unreachable", not a mismatch', async () => {
    const down = createServerCheck({ baseUrl: API, expected: 'dev', fetch: async () => { throw new TypeError('failed') } })
    expect(await down().catch((e) => [e.status, e.code])).toEqual([0, null])
    const proxy = createServerCheck({ baseUrl: API, expected: 'dev', fetch: async () => answer(502) })
    expect(await proxy().catch((e) => [e.status, e.code])).toEqual([0, null])
  })

  it('a 200 page that isn’t the API is a mismatch, never a pass', async () => {
    const fetch = async () => answer(200)
    expect(await createServerCheck({ baseUrl: API, expected: 'dev', fetch })().catch((e) => e.code)).toBe(ENVIRONMENT_MISMATCH)
  })

  it('keeps a confirmed answer for a minute, never a refusal', async () => {
    let clock = 0
    let environment = 'uat'
    const fetch = vi.fn(async () => answer(200, { environment }))
    const verify = createServerCheck({ baseUrl: API, expected: 'uat', fetch, now: () => clock })
    await verify()
    clock = 59_000
    await verify()
    expect(fetch).toHaveBeenCalledTimes(1)
    clock = 61_000
    environment = 'dev'
    await expect(verify()).rejects.toMatchObject({ code: ENVIRONMENT_MISMATCH })
    environment = 'uat'
    clock = 62_000
    await verify()
    expect(fetch).toHaveBeenCalledTimes(3)
  })

  it('a fresh check always asks, even with a confirmed answer kept', async () => {
    let environment = 'uat'
    const fetch = vi.fn(async () => answer(200, { environment }))
    const verify = createServerCheck({ baseUrl: API, expected: 'uat', fetch, now: () => 0 })
    await verify()
    environment = 'dev' // another server swapped in at the same address, within the minute
    await verify() // kept answer
    await expect(verify({ fresh: true })).rejects.toMatchObject({ code: ENVIRONMENT_MISMATCH })
    expect(fetch).toHaveBeenCalledTimes(2)
  })

  it('builds without an environment don’t ask', async () => {
    const fetch = vi.fn()
    await createServerCheck({ baseUrl: API, expected: '', fetch })()
    expect(fetch).not.toHaveBeenCalled()
  })
})
