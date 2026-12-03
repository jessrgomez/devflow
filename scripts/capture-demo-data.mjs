/*
 * Captures the DevFlow Demo APK's mock data (src/demo/fixtures/snapshot.json) from a DevFlow API
 * running the backend's "demo" profile on a FRESH database, so the demo shows exactly what the API
 * answers, in its exact shapes, with no test records in it.
 *
 *   1. Create an empty local database and start the API on it, e.g.
 *        SPRING_PROFILES_ACTIVE=dev,demo DEVFLOW_DB_NAME=devflow_demo_capture DEVFLOW_PORT=18091 ./mvnw spring-boot:run   (in backend/)
 *   2. node scripts/capture-demo-data.mjs http://127.0.0.1:18091
 *
 * Only GET requests (plus signing in and out). Never point it at production: it signs in with the
 * demo accounts, which only exist in the demo profile.
 */
import { mkdir, writeFile } from 'node:fs/promises'
import { dirname, resolve } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

const base = (process.argv[2] ?? 'http://127.0.0.1:18091').replace(/\/$/, '')
const out = resolve(dirname(fileURLToPath(import.meta.url)), '../src/demo/fixtures/snapshot.json')
const DEMO_PASSWORD = 'DevFlow-demo-2026'
const PERSONAS = ['daniel.okafor', 'sofia.alvarez', 'alex.rivera', 'hana.kim'].map((n) => `${n}@devflow.example`)

function client() {
  const jar = new Map()
  const cookieHeader = () => [...jar].map(([k, v]) => `${k}=${v}`).join('; ')
  async function call(method, path, body) {
    const headers = { Accept: 'application/json', Cookie: cookieHeader() }
    if (method !== 'GET') {
      headers['X-XSRF-TOKEN'] = jar.get('XSRF-TOKEN') ?? ''
      if (body !== undefined) headers['Content-Type'] = 'application/json'
    }
    const res = await fetch(`${base}/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
    for (const line of res.headers.getSetCookie()) {
      const [pair] = line.split(';')
      const at = pair.indexOf('=')
      jar.set(pair.slice(0, at).trim(), pair.slice(at + 1).trim())
    }
    const text = await res.text()
    let data
    try {
      data = text ? JSON.parse(text) : null
    } catch {
      data = text
    }
    return { status: res.status, body: data }
  }
  return { call }
}

async function capturePersona(email) {
  const { call } = client()
  await call('GET', '/auth/session') // sets the XSRF-TOKEN cookie
  const login = await call('POST', '/auth/login', { email, password: DEMO_PASSWORD })
  if (login.status !== 200) throw new Error(`Couldn't sign in as ${email}: ${login.status}`)
  const responses = {}
  const get = async (path) => {
    if (!(path in responses)) responses[path] = await call('GET', path)
    return responses[path]
  }
  const userId = login.body.user.id
  for (const path of [
    '/auth/session', '/users', '/projects', '/projects/permissions', '/projects/stats', '/workspace',
    '/me/preferences', '/notifications', '/admin/permissions', '/admin/settings', `/tasks?assigneeId=${userId}`,
    '/meetings/upcoming',
  ]) await get(path)
  for (const status of ['active', 'deactivated', 'removed']) {
    await get(`/admin/users?${new URLSearchParams({ status, q: '', role: '', eligibleOnly: 'false', page: 0, size: 100 })}`)
  }
  const projects = (await get('/projects')).body ?? []
  const allProjects = (await get('/projects/permissions')).body
  void allProjects
  for (const project of projects) {
    const p = `/projects/${encodeURIComponent(project.id)}`
    for (const sub of ['tasks', 'sprints/current', 'qa/summary', 'activity?limit=20', 'members', 'releases',
      'deployments', 'git-links', 'test-cases', 'test-results', 'channels', 'discussions', 'meetings',
      'calls/latest']) await get(`${p}/${sub}`)
    const meetings = responses[`${p}/meetings`].body
    for (const meeting of Array.isArray(meetings) ? meetings : []) await get(`/meetings/${encodeURIComponent(meeting.id)}`)
    const bugs = await get(`/bugs?${new URLSearchParams({ projectId: project.id, sort: 'newest', page: 0, size: 200 })}`)
    for (const bug of bugs.body?.items ?? bugs.body?.content ?? []) {
      await get(`/bugs/${encodeURIComponent(bug.key)}`)
      await get(`/bugs/${encodeURIComponent(bug.key)}/history`)
    }
    for (const task of (responses[`${p}/tasks`].body ?? [])) {
      const t = `/tasks/${encodeURIComponent(task.id)}`
      for (const sub of ['', '/git-links', '/test-results', '/messages']) await get(`${t}${sub}`)
    }
    for (const channel of (responses[`${p}/channels`].body ?? [])) await get(`/channels/${encodeURIComponent(channel.id)}/messages`)
  }
  await get(`/bugs?${new URLSearchParams({ sort: 'newest', page: 0, size: 200 })}`)
  const users = (await get('/users')).body ?? []
  if (responses['/admin/settings'].status === 200) {
    for (const user of users) await get(`/admin/audit-log?${new URLSearchParams({ userId: user.id, page: 0, size: 50 })}`)
  }
  await call('POST', '/auth/logout')
  return { email, userId, responses }
}

const personas = []
for (const email of PERSONAS) {
  const captured = await capturePersona(email)
  console.log(`${email}: ${Object.keys(captured.responses).length} responses`)
  personas.push(captured)
}
await mkdir(dirname(out), { recursive: true })
// File links (evidence) point at this API: keep them on the app, like the real app's own links.
const json = JSON.stringify({ capturedAt: new Date().toISOString(), personas }, null, 1).replaceAll(`${base}/api/`, '/api/')
await writeFile(out, `${json}\n`)
console.log(`Wrote ${out}`)
