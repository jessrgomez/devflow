/*
 * Builds the DevFlow DEV or UAT APK (debug-signed, for testing; docs/environments/android-build-guide.md):
 *
 *   npm run android:dev    DevFlow DEV, com.jessrgomez.devflow.dev, server DEVFLOW_DEV_API_URL
 *                          (default http://10.0.2.2:8080: the DEV backend on this computer, from the emulator)
 *   npm run android:uat    DevFlow UAT, com.jessrgomez.devflow.uat, server DEVFLOW_UAT_API_URL (required)
 *
 * Each environment reads only its own address variable (a DEV address set in this shell can't end up
 * in the UAT app). The APK goes to <artifacts>/<env>/DevFlow-<ENV>-v1.0.0-debug-<commit>.apk, where
 * <artifacts> is DEVFLOW_ARTIFACTS_DIR or %USERPROFILE%\DevFlowArtifacts: outside the repo and the
 * Gradle build folder, never over an existing file, never in the demo's folder.
 *
 *   1. checks: environment, server address, target file, no other build running
 *   2. the pages (vite build --mode android → dist-android-<env>) and cap sync, with DEVFLOW_ENV
 *   3. gradlew assembleDebug -PdevflowEnv=<env> (UAT on plain http: -PdevflowHttpHost, that host only)
 *   4. reads the APK back: package, label, version, SDKs, the packaged devflow-build.json (environment,
 *      server, commit), and that none of the local backend passwords (~/.devflow/env) is in it
 *   5. moves it to the target with its SHA-256 and a .json of what was checked
 *   6. whatever happened: the Android project gets the local build's pages back (npm run android:sync)
 */
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import {
  closeSync, constants, copyFileSync, existsSync, mkdirSync, openSync, readdirSync, readFileSync, rmSync, statSync, unlinkSync, writeFileSync,
} from 'node:fs'
import { homedir } from 'node:os'
import { dirname, join, resolve, sep } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'
import { inflateRawSync } from 'node:zlib'
import { androidBuildSettings } from '../src/platform/serverUrl.js'

const VERSION = '1.0.0'
const ENVIRONMENTS = { dev: 'DEVFLOW_DEV_API_URL', uat: 'DEVFLOW_UAT_API_URL' }
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const android = join(root, 'android')
const windows = process.platform === 'win32'

function fail(message) {
  console.error(`\nbuild-android-apk: ${message}`)
  process.exit(1)
}

// ---------- 1. Checks, before anything is built ----------
const environment = process.argv[2]
if (!Object.hasOwn(ENVIRONMENTS, environment)) fail('choose the environment: node scripts/build-android-apk.mjs dev|uat')
if (process.env.DEVFLOW_DEMO === '1') fail('DEVFLOW_DEMO=1 is set: the demo is built with npm run android:demo')
const ENV = environment.toUpperCase()
const appId = `com.jessrgomez.devflow.${environment}`
const versionName = `${VERSION}-${environment}`

let settings
try {
  settings = androidBuildSettings({ DEVFLOW_ENV: environment, DEVFLOW_ANDROID_API_URL: process.env[ENVIRONMENTS[environment]] ?? '' })
} catch (error) {
  fail(error.message.replace('DEVFLOW_ANDROID_API_URL', ENVIRONMENTS[environment]))
}

const git = (...args) => execFileSync('git', args, { cwd: root, encoding: 'utf8' }).trim()
/** Uncommitted changes: by content, not `git status` (cap sync rewrites two Gradle files with other line endings). */
function hasChanges() {
  try {
    execFileSync('git', ['diff', '--quiet', 'HEAD', '--'], { cwd: root, stdio: 'ignore' })
  } catch {
    return true
  }
  return git('ls-files', '--others', '--exclude-standard').length > 0
}
const dirty = hasChanges()
const commit = `${git('rev-parse', '--short', 'HEAD')}${dirty ? '-dirty' : ''}`

const artifacts = resolve(process.env.DEVFLOW_ARTIFACTS_DIR || join(homedir(), 'DevFlowArtifacts'))
const targetDir = join(artifacts, environment)
const target = join(targetDir, `DevFlow-${ENV}-v${VERSION}-debug-${commit}.apk`)
if ((target + sep).startsWith(join(artifacts, 'demo') + sep)) fail(`refusing to write into the demo's folder: ${target}`)
if (target.startsWith(join(android, 'app', 'build') + sep)) fail('the target must be outside the Gradle build folder')
if (existsSync(target)) fail(`${target} exists already; it is never replaced. Move it away to build this commit again.`)

const env = { ...process.env }
if (!env.ANDROID_HOME && !env.ANDROID_SDK_ROOT) {
  const sdk = windows ? join(env.LOCALAPPDATA ?? '', 'Android', 'Sdk') : join(env.HOME ?? '', 'Android', 'Sdk')
  if (existsSync(sdk)) env.ANDROID_HOME = sdk
}
const sdk = env.ANDROID_HOME || env.ANDROID_SDK_ROOT
const aapt = findAapt(sdk)
if (!aapt) fail('aapt not found in the Android SDK build-tools (needed to check the APK)')

// One Android build at a time: they share android/app/src/main/assets/public.
const lock = join(android, '.devflow-build.lock')
let lockFd
try {
  lockFd = openSync(lock, 'wx')
} catch {
  fail(`another Android build seems to be running (${lock}). If none is, delete that file.`)
}

console.log(`DevFlow ${ENV} APK: ${appId}, server ${settings.apiUrl}, commit ${commit}${dirty ? ' (uncommitted changes)' : ''}`)

// The original variables, minus the ones that pick an environment: the local build gets them back.
const localEnv = { ...env }
delete localEnv.DEVFLOW_ENV
delete localEnv.DEVFLOW_DEMO
const buildEnv = {
  ...localEnv,
  DEVFLOW_ENV: environment,
  DEVFLOW_ANDROID_API_URL: settings.apiUrl,
  DEVFLOW_APP_VERSION: versionName,
  DEVFLOW_BUILD_COMMIT: commit,
}
delete buildEnv.DEVFLOW_APP_URL // the built-in pages, never a development server's

function run(command, args, options = {}) {
  console.log(`\n> ${command} ${args.join(' ')}`)
  execFileSync(command, args, { cwd: root, stdio: 'inherit', shell: windows, ...options })
}

let report
try {
  // ---------- 2–3. Build ----------
  run('npx', ['vite', 'build', '--mode', 'android'], { env: buildEnv })
  run('npx', ['cap', 'sync', 'android'], { env: buildEnv })
  const gradleArgs = ['assembleDebug', `-PdevflowEnv=${environment}`]
  const api = new URL(settings.apiUrl)
  if (environment === 'uat' && api.protocol === 'http:') gradleArgs.push(`-PdevflowHttpHost=${api.hostname}`)
  run(join(android, windows ? 'gradlew.bat' : 'gradlew'), gradleArgs, { cwd: android, env: buildEnv })

  // ---------- 4. Read the APK back ----------
  const built = join(android, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk')
  const badging = execFileSync(aapt, ['dump', 'badging', built], { encoding: 'utf8' })
  const field = (pattern) => pattern.exec(badging)?.[1] ?? null
  const apk = {
    applicationId: field(/package: name='([^']+)'/),
    versionCode: field(/versionCode='([^']+)'/),
    versionName: field(/versionName='([^']+)'/),
    label: field(/application-label:'([^']*)'/),
    minSdk: field(/sdkVersion:'([^']+)'/),
    targetSdk: field(/targetSdkVersion:'([^']+)'/),
  }
  const entries = readZip(built)
  const infoEntry = entries.get('assets/public/devflow-build.json')
  const packaged = infoEntry ? JSON.parse(infoEntry().toString('utf8')) : null
  const secrets = localSecrets()
  // UAT: HTTPS only, plus plain http to its one host if it is http (android/app/build.gradle).
  let network = 'not checked (DEV keeps the debug rules)'
  let networkOk = true
  if (environment === 'uat') {
    const tree = execFileSync(aapt, ['dump', 'xmltree', built, 'res/xml/network_security_config.xml'], { encoding: 'utf8' })
    const base = /E: base-config[\s\S]*?cleartextTrafficPermitted=\(type 0x12\)(0x[0-9a-f]+)/.exec(tree)?.[1]
    const domains = (tree.match(/E: domain-config/g) ?? []).length
    networkOk = base === '0x0' && domains === (api.protocol === 'http:' ? 1 : 0)
    network = `base cleartext ${base === '0x0' ? 'off' : (base ?? 'missing')}, ${domains} plain-http host(s)`
  }
  const leaked = [...entries].filter(([name]) => name.startsWith('assets/')).some(([, read]) => {
    const text = read().toString('latin1')
    return secrets.some((secret) => text.includes(secret))
  })

  const checks = [
    ['package', apk.applicationId === appId, apk.applicationId],
    ['label', apk.label === `DevFlow ${ENV}`, apk.label],
    ['version', apk.versionName === versionName, apk.versionName],
    ['packaged environment', packaged?.environment === environment, packaged?.environment ?? 'missing'],
    ['packaged server', packaged?.apiUrl === settings.apiUrl, packaged?.apiUrl ?? 'missing'],
    ['packaged commit', packaged?.commit === commit, packaged?.commit ?? 'missing'],
    ['network rules', networkOk, network],
    ['no local backend passwords in the app', !leaked, leaked ? 'FOUND' : `none of ${secrets.length} found`],
  ]
  console.log('\nChecks:')
  for (const [name, ok, value] of checks) console.log(`  ${ok ? 'ok  ' : 'FAIL'} ${name}: ${value}`)
  if (checks.some(([, ok]) => !ok)) throw new Error('the APK is not what was asked for; it was not kept')

  // ---------- 5. Keep it ----------
  mkdirSync(targetDir, { recursive: true })
  // COPYFILE_EXCL / 'wx': never over a file, even one that appeared during the build.
  copyFileSync(built, target, constants.COPYFILE_EXCL)
  unlinkSync(built)
  const sha256 = createHash('sha256').update(readFileSync(target)).digest('hex')
  report = {
    file: target,
    sizeBytes: statSync(target).size,
    sha256,
    ...apk,
    environment,
    apiUrl: settings.apiUrl,
    commit,
    builtAt: new Date().toISOString(),
    buildType: 'debug (debug-signed, not for release)',
  }
  writeFileSync(`${target}.json`, `${JSON.stringify(report, null, 2)}\n`, { flag: 'wx' })
} catch (error) {
  console.error(`\nbuild-android-apk: ${error.message}`)
  process.exitCode = 1
} finally {
  // ---------- 6. The local build's pages back in the Android project ----------
  try {
    run('npm', ['run', 'android:sync'], { env: localEnv })
  } finally {
    closeSync(lockFd)
    rmSync(lock, { force: true })
  }
}

if (report) {
  console.log(`\nDevFlow ${ENV} APK: ${report.file}`)
  console.log(`  ${report.sizeBytes} bytes, SHA-256 ${report.sha256}`)
  console.log(`  ${report.applicationId} ${report.versionName} (${report.versionCode}), SDK ${report.minSdk}–${report.targetSdk}`)
  console.log('The Android project is back to the local build; rebuild it before installing DevFlow itself.')
}

/** The newest build-tools' aapt, or null. */
function findAapt(sdkDir) {
  const tools = sdkDir && join(sdkDir, 'build-tools')
  if (!tools || !existsSync(tools)) return null
  const versions = readdirSync(tools).sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
  for (const version of versions) {
    const file = join(tools, version, windows ? 'aapt.exe' : 'aapt')
    if (existsSync(file)) return file
  }
  return null
}

/** Password, secret and token values in ~/.devflow/env/*.env (never printed), 8+ characters. */
function localSecrets() {
  const dir = join(homedir(), '.devflow', 'env')
  if (!existsSync(dir)) return []
  const values = []
  for (const name of readdirSync(dir).filter((f) => f.endsWith('.env'))) {
    for (const line of readFileSync(join(dir, name), 'utf8').split(/\r?\n/)) {
      const match = /^\s*([A-Z0-9_]*(PASSWORD|SECRET|TOKEN)[A-Z0-9_]*)\s*=\s*(.+?)\s*$/.exec(line)
      if (match && match[3].length >= 8) values.push(match[3])
    }
  }
  return values
}

/** The files in a zip (an APK): name → () => contents. Stored and deflated entries; no zip64 (APKs are small). */
function readZip(file) {
  const data = readFileSync(file)
  let end = data.length - 22
  while (end >= 0 && data.readUInt32LE(end) !== 0x06054b50) end -= 1
  if (end < 0) throw new Error(`${file} is not a zip file`)
  const count = data.readUInt16LE(end + 10)
  let at = data.readUInt32LE(end + 16)
  const entries = new Map()
  for (let i = 0; i < count; i += 1) {
    if (data.readUInt32LE(at) !== 0x02014b50) throw new Error('damaged zip directory')
    const method = data.readUInt16LE(at + 10)
    const size = data.readUInt32LE(at + 20)
    const nameLength = data.readUInt16LE(at + 28)
    const extraLength = data.readUInt16LE(at + 30)
    const commentLength = data.readUInt16LE(at + 32)
    const local = data.readUInt32LE(at + 42)
    const name = data.toString('utf8', at + 46, at + 46 + nameLength)
    entries.set(name, () => {
      const start = local + 30 + data.readUInt16LE(local + 26) + data.readUInt16LE(local + 28)
      const body = data.subarray(start, start + size)
      if (method === 0) return body
      if (method === 8) return inflateRawSync(body)
      throw new Error(`${name}: compression ${method} not supported`)
    })
    at += 46 + nameLength + extraLength + commentLength
  }
  return entries
}
