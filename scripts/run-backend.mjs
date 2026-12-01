/*
 * Starts a local DevFlow backend for one environment (docs/environments/development-setup.md):
 *
 *   node scripts/run-backend.mjs dev     DEV on http://127.0.0.1:8080 (database devflow_dev)
 *   node scripts/run-backend.mjs uat     UAT on http://127.0.0.1:8081 (database devflow_uat)
 *
 * Settings come from %USERPROFILE%\.devflow\env\<env>.env (or the file DEVFLOW_ENV_FILE names), never
 * from the repo, and never from this shell: DEVFLOW_* and SPRING_* variables set here are left out, so
 * a UAT start can't pick up a DEV setting. It runs the built jar (cd backend && mvnw package
 * -DskipTests), so DEV and UAT can run side by side. Passwords are never printed.
 */
import { spawn } from 'node:child_process'
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { homedir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

const ENVIRONMENTS = ['dev', 'uat']
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')

function fail(message) {
  console.error(`run-backend: ${message}`)
  process.exit(1)
}

const environment = process.argv[2]
if (!ENVIRONMENTS.includes(environment)) fail(`choose the environment: node scripts/run-backend.mjs ${ENVIRONMENTS.join('|')}`)

const file = process.env.DEVFLOW_ENV_FILE || join(homedir(), '.devflow', 'env', `${environment}.env`)
if (!existsSync(file)) fail(`no settings file at ${file} (see docs/environments/development-setup.md)`)

/** KEY=VALUE lines; # comments and blank lines skipped. */
const settings = {}
for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
  const text = line.trim()
  if (!text || text.startsWith('#')) continue
  const at = text.indexOf('=')
  if (at < 1) fail(`${file}: not KEY=VALUE: ${text.slice(0, 40)}`)
  settings[text.slice(0, at).trim()] = text.slice(at + 1).trim().replace(/^(["'])(.*)\1$/, '$2')
}

const profiles = (settings.SPRING_PROFILES_ACTIVE ?? '').split(',').map((p) => p.trim())
const others = ['dev', 'uat', 'prod'].filter((p) => p !== environment && profiles.includes(p))
if (!profiles.includes(environment) || others.length) {
  fail(`${file} is not a ${environment} file (SPRING_PROFILES_ACTIVE=${settings.SPRING_PROFILES_ACTIVE ?? ''})`)
}

const target = join(root, 'backend', 'target')
const jar = existsSync(target) && readdirSync(target).find((f) => /^devflow-backend-.*\.jar$/.test(f))
if (!jar) fail('no backend jar yet: cd backend && mvnw package -DskipTests')

// Also the JVM's own option variables: a -Dspring... in them would outrank the file.
const env = Object.fromEntries(
  Object.entries(process.env).filter(([key]) => !/^(DEVFLOW_|SPRING_|JAVA_TOOL_OPTIONS$|_JAVA_OPTIONS$|JDK_JAVA_OPTIONS$)/i.test(key)),
)
Object.assign(env, settings)

console.log(`DevFlow ${environment.toUpperCase()} backend: profiles ${settings.SPRING_PROFILES_ACTIVE}, ` +
  `http://${settings.DEVFLOW_ADDRESS || '127.0.0.1'}:${settings.DEVFLOW_PORT || '8080'}, database ${settings.DEVFLOW_DB_NAME ?? 'devflow'} ` +
  `as ${settings.DEVFLOW_DB_USER ?? 'devflow'} (settings: ${file})`)

const child = spawn('java', ['-jar', join(target, jar)], { cwd: join(root, 'backend'), env, stdio: 'inherit' })
child.on('exit', (code) => process.exit(code ?? 1))
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => child.kill(signal))
