/*
 * Builds a signed Android release (docs/release/android-release-build.md):
 *
 *   npm run android:release       the production app "DevFlow", com.jessrgomez.devflow: APK + AAB
 *                                 → <artifacts>/production/DevFlow-v<version>-release.apk / .aab
 *   npm run android:release:uat   a UAT release candidate "DevFlow UAT", com.jessrgomez.devflow.uat:
 *                                 a release (not debuggable) APK signed with the UAT key, for QA
 *                                 → <artifacts>/uat/DevFlow-UAT-v<version>-rc<versionCode>-<commit>.apk
 *
 * Inputs (environment variables; nothing on the command line, nothing from the repo):
 *   DEVFLOW_PROD_API_URL / DEVFLOW_UAT_API_URL   the server, required (prod: a public https:// one)
 *   DEVFLOW_SIGNING_PROPERTIES   the signing settings, default %USERPROFILE%\.devflow\signing\release\
 *                                release.properties (prod) or ...\signing\uat\uat.properties (uat):
 *                                storeFile, keyAlias, certSha256 (the certificate the result must carry),
 *                                and only for a key whose passwords may be kept there, storePassword /
 *                                keyPassword (docs/release/signing-key-management.md)
 *   DEVFLOW_SIGNING_STORE_PASSWORD / DEVFLOW_SIGNING_KEY_PASSWORD   otherwise; asked for (hidden) when unset
 *   DEVFLOW_BUNDLETOOL_JAR       bundletool-all, to check the AAB; default the newest
 *                                %USERPROFILE%\.devflow\tools\bundletool-all-*.jar
 *   DEVFLOW_ARTIFACTS_DIR        default %USERPROFILE%\DevFlowArtifacts
 *   DEVFLOW_RELEASE_DRY_RUN=1    prod only: a test of this pipeline (e.g. with a throwaway key): no tag
 *                                needed, written to <artifacts>/pipeline-test/ as
 *                                DevFlow-v<version>-PIPELINE-TEST-<commit>.*, never to production/
 *
 *   1. checks: no uncommitted changes; prod: HEAD is tagged v<version>; the version is higher than
 *      every release kept; the server; the signing settings; the tools; no target file exists
 *   2. the pages (vite build --mode android → dist-android-<env>) and cap sync, with DEVFLOW_ENV
 *   3. gradlew --no-daemon assembleRelease (+ bundleRelease for prod) -PdevflowEnv=<env>; the passwords
 *      reach that process only, as environment variables
 *   4. checks the result: signature (apksigner / jarsigner: the expected certificate, not a debug one),
 *      package, label, version, not debuggable, 16 KB alignment, the packaged environment, server and
 *      commit, the network rules, no development server, no mixed content (prod), and that none of
 *      the local passwords, the signing passwords, the demo password or a development address is in it;
 *      the AAB with bundletool validate and its manifest
 *   5. keeps it: copied next to a .json of what was checked, read-only, never over an existing file;
 *      the signed files are removed from the Gradle build folder
 *   6. whatever happened: the Android project gets the local build's pages back (npm run android:sync)
 */
import { execFileSync, spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import {
  chmodSync, closeSync, constants, copyFileSync, existsSync, mkdirSync, openSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync,
} from 'node:fs'
import { homedir } from 'node:os'
import { basename, dirname, isAbsolute, join, resolve, sep } from 'node:path'
import process from 'node:process'
import { androidBuildSettings } from '../src/platform/serverUrl.js'
import { android, androidSdk, findBuildTool, git, hasChanges, localSecrets, readVersion, readZip, root, windows } from './android-tools.mjs'

const BUILDS = {
  prod: {
    urlVariable: 'DEVFLOW_PROD_API_URL',
    appId: 'com.jessrgomez.devflow',
    label: 'DevFlow',
    signing: join(homedir(), '.devflow', 'signing', 'release', 'release.properties'),
    bundle: true,
  },
  uat: {
    urlVariable: 'DEVFLOW_UAT_API_URL',
    appId: 'com.jessrgomez.devflow.uat',
    label: 'DevFlow UAT',
    signing: join(homedir(), '.devflow', 'signing', 'uat', 'uat.properties'),
    bundle: false,
  },
}
/** Strings that must never be in a release: the shared demo accounts' password, development addresses. */
const FORBIDDEN_TEXT = ['DevFlow-demo-2026', 'Demo123!', 'http://10.0.2.2', 'http://localhost', 'http://127.0.0.1']

function fail(message) {
  console.error(`\nbuild-android-release: ${message}`)
  process.exit(1)
}

// ---------- 1. Checks, before anything is built ----------
const environment = process.argv[2]
if (!Object.hasOwn(BUILDS, environment)) fail('choose the build: node scripts/build-android-release.mjs prod|uat')
const build = BUILDS[environment]
const dryRun = process.env.DEVFLOW_RELEASE_DRY_RUN === '1'
if (dryRun && environment !== 'prod') fail('DEVFLOW_RELEASE_DRY_RUN is for the production pipeline only')
if (process.env.DEVFLOW_DEMO === '1') fail('DEVFLOW_DEMO=1 is set: the demo is built with npm run android:demo')

const { versionName, versionCode } = readVersion()
const appVersion = environment === 'prod' ? versionName : `${versionName}-${environment}`

let settings
try {
  settings = androidBuildSettings({ DEVFLOW_ENV: environment, DEVFLOW_ANDROID_API_URL: process.env[build.urlVariable] ?? '' })
} catch (error) {
  fail(error.message.replace('DEVFLOW_ANDROID_API_URL', build.urlVariable))
}

if (hasChanges()) fail('there are uncommitted changes (or new files): a release is built from a commit only. Commit or stash them.')
const commit = git('rev-parse', '--short', 'HEAD')
const tag = `v${versionName}`
const tagged = git('tag', '--points-at', 'HEAD').split(/\r?\n/).includes(tag)
if (environment === 'prod' && !dryRun && !tagged) {
  fail(`HEAD (${commit}) isn't tagged ${tag}. Tag the release commit first: git tag -a ${tag} -m "DevFlow ${versionName}"`)
}

const artifacts = resolve(process.env.DEVFLOW_ARTIFACTS_DIR || join(homedir(), 'DevFlowArtifacts'))
const targetDir = join(artifacts, dryRun ? 'pipeline-test' : environment === 'prod' ? 'production' : 'uat')
const stem = dryRun
  ? `DevFlow-v${versionName}-PIPELINE-TEST-${commit}`
  : environment === 'prod'
    ? `DevFlow-v${versionName}-release`
    : `DevFlow-UAT-v${versionName}-rc${versionCode}-${commit}`
const targets = { apk: join(targetDir, `${stem}.apk`), ...(build.bundle && { aab: join(targetDir, `${stem}.aab`) }) }
for (const target of Object.values(targets)) {
  if ((target + sep).startsWith(join(artifacts, 'demo') + sep)) fail(`refusing to write into the demo's folder: ${target}`)
  if (target.startsWith(join(android, 'app', 'build') + sep)) fail('the target must be outside the Gradle build folder')
  if (existsSync(target)) fail(`${target} exists already; it is never replaced. Raise the version (android/version.properties).`)
}

// versionCode: higher than every release of this app kept in the target folder (Android refuses lower).
if (!dryRun) {
  const kept = existsSync(targetDir) ? readdirSync(targetDir).filter((name) => name.endsWith('.json')) : []
  for (const name of kept) {
    let info
    try {
      info = JSON.parse(readFileSync(join(targetDir, name), 'utf8'))
    } catch {
      continue
    }
    if (info.applicationId === build.appId && String(info.buildType ?? '').startsWith('release') && Number(info.versionCode) >= versionCode) {
      fail(`${name} already has versionCode ${info.versionCode}: raise versionCode in android/version.properties above it.`)
    }
  }
}

// Signing: the settings file, its certificate, the passwords (never printed).
const signingFile = resolve(process.env.DEVFLOW_SIGNING_PROPERTIES || build.signing)
if (!existsSync(signingFile)) fail(`no signing settings at ${signingFile} (docs/release/signing-key-management.md)`)
if ((signingFile + sep).startsWith(root + sep)) fail('the signing settings must be outside the repo')
const signing = readProperties(signingFile)
const keystore = signing.storeFile && (isAbsolute(signing.storeFile) ? signing.storeFile : join(dirname(signingFile), signing.storeFile))
if (!keystore || !existsSync(keystore)) fail(`${signingFile}: storeFile names no keystore`)
if ((resolve(keystore) + sep).startsWith(root + sep)) fail('the keystore must be outside the repo')
if (!signing.keyAlias) fail(`${signingFile}: keyAlias is missing`)
const expectedCert = String(signing.certSha256 ?? '').replace(/[^0-9a-f]/gi, '').toLowerCase()
if (!/^[0-9a-f]{64}$/.test(expectedCert)) fail(`${signingFile}: certSha256 (the key's certificate SHA-256) is missing or not 64 hex digits`)

const { env, sdk } = androidSdk(process.env)
const tools = {
  aapt: findBuildTool(sdk, 'aapt'),
  aapt2: findBuildTool(sdk, 'aapt2'),
  apksigner: findBuildTool(sdk, 'apksigner'),
  zipalign: findBuildTool(sdk, 'zipalign'),
}
for (const [name, tool] of Object.entries(tools)) if (!tool) fail(`${name} not found in the Android SDK build-tools`)
const javaBin = (name) => {
  const file = env.JAVA_HOME && join(env.JAVA_HOME, 'bin', windows ? `${name}.exe` : name)
  return file && existsSync(file) ? file : name
}
let bundletool = null
if (build.bundle) {
  bundletool = process.env.DEVFLOW_BUNDLETOOL_JAR || newest(join(homedir(), '.devflow', 'tools'), /^bundletool-all-.*\.jar$/)
  if (!bundletool || !existsSync(bundletool)) {
    fail('bundletool-all not found (DEVFLOW_BUNDLETOOL_JAR or %USERPROFILE%\\.devflow\\tools\\bundletool-all-<version>.jar): needed to check the AAB')
  }
}

const storePassword = process.env.DEVFLOW_SIGNING_STORE_PASSWORD || signing.storePassword || (await askHidden(`Keystore password (${basename(keystore)}): `))
if (!storePassword) fail('no keystore password: set DEVFLOW_SIGNING_STORE_PASSWORD or run this in a terminal to be asked')
const keyPassword = process.env.DEVFLOW_SIGNING_KEY_PASSWORD || signing.keyPassword ||
  (process.stdin.isTTY ? await askHidden('Key password (Enter: the same as the keystore\'s): ') : '') || storePassword
const signingSecrets = [storePassword, keyPassword].filter((value) => value.length >= 6)

// One Android build at a time: they share android/app/src/main/assets/public.
const lock = join(android, '.devflow-build.lock')
let lockFd
try {
  lockFd = openSync(lock, 'wx')
} catch {
  fail(`another Android build seems to be running (${lock}). If none is, delete that file.`)
}

console.log(`${build.label} ${dryRun ? 'PIPELINE TEST' : environment === 'prod' ? 'release' : 'release candidate'}: ` +
  `${build.appId} ${appVersion} (${versionCode}), server ${settings.apiUrl}, commit ${commit}${tagged ? ` (${tag})` : ''}`)

// The original variables, minus the ones that pick an environment or turn on development code.
const localEnv = { ...env }
for (const name of ['DEVFLOW_ENV', 'DEVFLOW_DEMO', 'DEVFLOW_APP_URL', 'NODE_ENV', 'DEVFLOW_SIGNING_STORE_PASSWORD', 'DEVFLOW_SIGNING_KEY_PASSWORD']) {
  delete localEnv[name]
}
const pagesEnv = {
  ...localEnv,
  DEVFLOW_ENV: environment,
  DEVFLOW_ANDROID_API_URL: settings.apiUrl,
  DEVFLOW_APP_VERSION: appVersion,
  DEVFLOW_BUILD_COMMIT: commit,
}
// Only Gradle gets the signing settings and passwords.
const gradleEnv = {
  ...pagesEnv,
  DEVFLOW_SIGNING_PROPERTIES: signingFile,
  DEVFLOW_SIGNING_STORE_PASSWORD: storePassword,
  DEVFLOW_SIGNING_KEY_PASSWORD: keyPassword,
}

const outputs = {
  apk: join(android, 'app', 'build', 'outputs', 'apk', 'release', 'app-release.apk'),
  aab: join(android, 'app', 'build', 'outputs', 'bundle', 'release', 'app-release.aab'),
}

function run(command, args, options = {}) {
  console.log(`\n> ${basename(command)} ${args.join(' ')}`)
  execFileSync(command, args, { cwd: root, stdio: 'inherit', shell: windows, ...options })
}
const capture = (command, args) =>
  execFileSync(command, args, { encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, shell: windows && command.endsWith('.bat') })

const checks = []
const check = (name, ok, value) => checks.push([name, Boolean(ok), value])

let report
try {
  // Nothing from an earlier build can be taken for this one.
  rmSync(join(android, 'app', 'build', 'outputs', 'apk', 'release'), { recursive: true, force: true })
  rmSync(join(android, 'app', 'build', 'outputs', 'bundle', 'release'), { recursive: true, force: true })

  // ---------- 2–3. Build ----------
  run('npx', ['vite', 'build', '--mode', 'android'], { env: pagesEnv })
  run('npx', ['cap', 'sync', 'android'], { env: pagesEnv })
  const gradleArgs = ['--no-daemon', 'assembleRelease', ...(build.bundle ? ['bundleRelease'] : []), `-PdevflowEnv=${environment}`]
  const api = new URL(settings.apiUrl)
  if (environment === 'uat' && api.protocol === 'http:') gradleArgs.push(`-PdevflowHttpHost=${api.hostname}`)
  run(join(android, windows ? 'gradlew.bat' : 'gradlew'), gradleArgs, { cwd: android, env: gradleEnv })

  // ---------- 4. Check what was built ----------
  const apk = inspectApk(outputs.apk)
  check('APK package', apk.applicationId === build.appId, apk.applicationId)
  check('APK label', apk.label === build.label, apk.label)
  check('APK version', apk.versionName === appVersion && apk.versionCode === String(versionCode), `${apk.versionName} (${apk.versionCode})`)
  check('APK not debuggable', !apk.debuggable, apk.debuggable ? 'DEBUGGABLE' : 'release')
  check('APK signature verifies', apk.signer.verified, apk.signer.verified ? `v2 ${apk.signer.v2}, v3 ${apk.signer.v3}` : 'DOES NOT VERIFY')
  check('APK signed with the expected key', apk.signer.certSha256 === expectedCert, apk.signer.certSha256 ?? 'none')
  check('APK not debug-signed', apk.signer.dn && !/CN=Android Debug/i.test(apk.signer.dn), apk.signer.dn ?? 'no signer')
  check('APK 16 KB aligned', apk.aligned, apk.aligned ? 'ok' : 'NOT ALIGNED')
  checkContents('APK', apk.entries, 'assets/')
  check('APK network rules', apk.network.ok, apk.network.text)

  let aab = null
  if (build.bundle) {
    aab = inspectAab(outputs.aab)
    check('AAB valid (bundletool validate)', aab.valid, aab.valid ? 'ok' : aab.validateError)
    check('AAB package', aab.applicationId === build.appId, aab.applicationId)
    check('AAB version', aab.versionName === appVersion && aab.versionCode === String(versionCode), `${aab.versionName} (${aab.versionCode})`)
    check('AAB not debuggable', !aab.debuggable, aab.debuggable ? 'DEBUGGABLE' : 'release')
    check('AAB signature verifies (jarsigner)', aab.verified, aab.verified ? 'jar verified' : 'DOES NOT VERIFY')
    check('AAB signed with the expected key', aab.certSha256 === expectedCert, aab.certSha256 ?? 'none')
    checkContents('AAB', aab.entries, 'base/assets/')
  }

  console.log('\nChecks:')
  for (const [name, ok, value] of checks) console.log(`  ${ok ? 'ok  ' : 'FAIL'} ${name}: ${value}`)
  if (checks.some(([, ok]) => !ok)) throw new Error('the build is not what was asked for; nothing was kept')

  // ---------- 5. Keep it ----------
  mkdirSync(targetDir, { recursive: true })
  const toolchain = {
    node: process.version,
    java: firstLine(spawnSync(javaBin('java'), ['-version'], { encoding: 'utf8' }).stderr ?? '') || 'unknown',
    buildTools: tools.apksigner.version,
    ...(bundletool && { bundletool: basename(bundletool) }),
  }
  const common = {
    applicationId: build.appId,
    label: build.label,
    versionName: appVersion,
    versionCode,
    minSdk: apk.minSdk,
    targetSdk: apk.targetSdk,
    environment,
    apiUrl: settings.apiUrl,
    commit,
    tag: tagged ? tag : null,
    buildType: environment === 'prod' ? 'release' : 'release (UAT release candidate, not production)',
    purpose: dryRun
      ? 'PIPELINE TEST ONLY: signed with a throwaway key, never to be installed, distributed or uploaded'
      : environment === 'prod' ? 'production release (distribution needs the owner’s approval)' : 'internal QA release candidate (UAT server)',
    signingCertSha256: expectedCert,
    builtAt: new Date().toISOString(),
    toolchain,
    checks: Object.fromEntries(checks.map(([name, , value]) => [name, value])),
  }
  report = {}
  for (const [kind, target] of Object.entries(targets)) {
    copyFileSync(outputs[kind], target, constants.COPYFILE_EXCL)
    const sha256 = createHash('sha256').update(readFileSync(target)).digest('hex')
    report[kind] = { file: basename(target), path: target, sizeBytes: statSync(target).size, sha256, format: kind.toUpperCase(), ...common }
    if (kind === 'apk') report[kind].signatureSchemes = { v2: apk.signer.v2, v3: apk.signer.v3 }
    writeFileSync(`${target}.json`, `${JSON.stringify(report[kind], null, 2)}\n`, { flag: 'wx' })
    chmodSync(target, 0o444)
    chmodSync(`${target}.json`, 0o444)
  }
} catch (error) {
  console.error(`\nbuild-android-release: ${error.message}`)
  process.exitCode = 1
} finally {
  // Signed files only where they were kept, not in the build folder.
  rmSync(join(android, 'app', 'build', 'outputs', 'apk', 'release'), { recursive: true, force: true })
  rmSync(join(android, 'app', 'build', 'outputs', 'bundle', 'release'), { recursive: true, force: true })
  // ---------- 6. The local build's pages back in the Android project ----------
  try {
    run('npm', ['run', 'android:sync'], { env: localEnv })
  } finally {
    closeSync(lockFd)
    rmSync(lock, { force: true })
  }
}

if (report) {
  for (const item of Object.values(report)) {
    console.log(`\n${item.format}: ${item.path}`)
    console.log(`  ${item.sizeBytes} bytes, SHA-256 ${item.sha256}`)
    console.log(`  ${item.applicationId} ${item.versionName} (${item.versionCode}), signing certificate SHA-256 ${item.signingCertSha256}`)
  }
  if (dryRun) console.log('\nPIPELINE TEST: these files are signed with the test key. Never install, distribute or upload them.')
  console.log('Nothing was distributed or uploaded. The Android project is back to the local build (DevFlow Local).')
}

// ---------- helpers ----------

/** The text checks on a built file's contents: what it was built for, and what must not be in it. */
function checkContents(kind, entries, assets) {
  const read = (name) => entries.get(name)?.().toString('utf8')
  const info = read(`${assets}public/devflow-build.json`)
  const packaged = info ? JSON.parse(info) : null
  check(`${kind} packaged environment`, packaged?.environment === environment, packaged?.environment ?? 'missing')
  check(`${kind} packaged server`, packaged?.apiUrl === settings.apiUrl, packaged?.apiUrl ?? 'missing')
  check(`${kind} packaged version and commit`, packaged?.version === appVersion && packaged?.commit === commit,
    `${packaged?.version ?? 'missing'} ${packaged?.commit ?? ''}`)
  const capacitor = JSON.parse(read(`${assets}capacitor.config.json`) ?? '{}')
  check(`${kind} built-in pages (no development server)`, !capacitor.server?.url, capacitor.server?.url ?? 'built in')
  const mixedOk = environment === 'prod' ? capacitor.android?.allowMixedContent !== true : true
  check(`${kind} mixed content`, mixedOk, capacitor.android?.allowMixedContent ? 'allowed' : 'blocked')
  const keys = [...entries.keys()].filter((name) => /\.(jks|keystore|p12|pfx)$|(keystore|signing|release|uat)\.properties$/i.test(name))
  check(`${kind} no keystore or signing settings inside`, keys.length === 0, keys.length ? keys.join(', ') : 'none')
  const secrets = localSecrets()
  let leakedSecret = false
  let leakedText = []
  for (const [name, readEntry] of entries) {
    const text = readEntry().toString('latin1')
    if ([...secrets, ...signingSecrets].some((secret) => text.includes(secret))) leakedSecret = true
    if (name.startsWith(assets)) leakedText.push(...FORBIDDEN_TEXT.filter((value) => text.includes(value)))
  }
  leakedText = [...new Set(leakedText)]
  check(`${kind} no local or signing passwords`, !leakedSecret, leakedSecret ? 'FOUND' : `none of ${secrets.length + signingSecrets.length} found`)
  check(`${kind} no demo password or development address`, leakedText.length === 0, leakedText.length ? leakedText.join(', ') : 'none')
}

function inspectApk(file) {
  const badging = capture(tools.aapt.file, ['dump', 'badging', file])
  const field = (pattern) => pattern.exec(badging)?.[1] ?? null
  const signer = capture(tools.apksigner.file, ['verify', '--verbose', '--print-certs', file])
  // Release builds shorten resource paths (res/xml/... becomes res/Xy.xml): find the file by its name.
  const resources = capture(tools.aapt2.file, ['dump', 'resources', file])
  const networkFile = /xml\/network_security_config\s+\(\)\s+\(file\)\s+(\S+)/.exec(resources)?.[1]
  if (!networkFile) throw new Error('the APK has no network_security_config resource')
  const tree = capture(tools.aapt.file, ['dump', 'xmltree', file, networkFile])
  const base = /E: base-config[\s\S]*?cleartextTrafficPermitted=\(type 0x12\)(0x[0-9a-f]+)/.exec(tree)?.[1]
  const domains = (tree.match(/E: domain-config/g) ?? []).length
  const httpHosts = environment === 'uat' && new URL(settings.apiUrl).protocol === 'http:' ? 1 : 0
  let aligned = true
  try {
    capture(tools.zipalign.file, ['-c', '-P', '16', '4', file])
  } catch {
    aligned = false
  }
  return {
    applicationId: field(/package: name='([^']+)'/),
    versionCode: field(/versionCode='([^']+)'/),
    versionName: field(/versionName='([^']+)'/),
    label: field(/application-label:'([^']*)'/),
    minSdk: field(/sdkVersion:'([^']+)'/),
    targetSdk: field(/targetSdkVersion:'([^']+)'/),
    debuggable: /application-debuggable/.test(badging),
    signer: signerOf(signer),
    aligned,
    network: {
      ok: base === '0x0' && domains === httpHosts,
      text: `base cleartext ${base === '0x0' ? 'off' : (base ?? 'missing')}, ${domains} plain-http host(s)`,
    },
    entries: readZip(file),
  }
}

/**
 * apksigner verify --verbose --print-certs: "V2 Signer: certificate SHA-256 digest: ..." per scheme
 * (or "Signer #1 ..."). Exactly one signer, the same certificate in every scheme, or certSha256 is null.
 */
function signerOf(text) {
  const digests = [...new Set([...text.matchAll(/Signer[^:\n]*: certificate SHA-256 digest: ([0-9a-f]{64})/g)].map((m) => m[1]))]
  const signers = Number(/Number of signers: (\d+)/.exec(text)?.[1] ?? 0)
  return {
    verified: /^Verifies\s*$/m.test(text),
    v2: /Verified using v2 scheme \(APK Signature Scheme v2\): true/.test(text),
    v3: /Verified using v3 scheme \(APK Signature Scheme v3\): true/.test(text),
    dn: /Signer[^:\n]*: certificate DN: (.+)/.exec(text)?.[1]?.trim() ?? null,
    certSha256: signers === 1 && digests.length === 1 ? digests[0] : null,
  }
}

function inspectAab(file) {
  let valid = true
  let validateError = ''
  try {
    capture(javaBin('java'), ['-jar', bundletool, 'validate', `--bundle=${file}`])
  } catch (error) {
    valid = false
    validateError = firstLine(String(error.stderr || error.message))
  }
  const manifest = capture(javaBin('java'), ['-jar', bundletool, 'dump', 'manifest', `--bundle=${file}`])
  const attr = (name) => new RegExp(`${name}="([^"]*)"`).exec(manifest)?.[1] ?? null
  // Not -strict: that turns "the signer's certificate is self-signed" into an error, and every Android
  // signing certificate is self-signed. Which certificate it is gets checked below (keytool).
  let verified
  try {
    const output = capture(javaBin('jarsigner'), ['-verify', file])
    verified = /jar verified\./.test(output) && !/unsigned/i.test(output)
  } catch {
    verified = false
  }
  const printed = capture(javaBin('keytool'), ['-printcert', '-jarfile', file])
  const certSha256 = /SHA256:\s*([0-9A-F:]+)/i.exec(printed)?.[1]?.replace(/:/g, '').toLowerCase() ?? null
  return {
    valid,
    validateError,
    applicationId: attr('package'),
    versionCode: attr('android:versionCode'),
    versionName: attr('android:versionName'),
    debuggable: attr('android:debuggable') === 'true',
    verified,
    certSha256,
    entries: readZip(file),
  }
}

/** KEY=VALUE lines (Java properties, simple form); # and ! comments skipped. */
function readProperties(file) {
  const values = {}
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    const text = line.trim()
    if (!text || text.startsWith('#') || text.startsWith('!')) continue
    const at = text.search(/[=:]/)
    if (at > 0) values[text.slice(0, at).trim()] = text.slice(at + 1).trim()
  }
  return values
}

function newest(dir, pattern) {
  if (!existsSync(dir)) return null
  const files = readdirSync(dir).filter((name) => pattern.test(name)).sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
  return files.length ? join(dir, files[0]) : null
}

function firstLine(text) {
  return String(text).split(/\r?\n/).find((line) => line.trim())?.trim() ?? ''
}

/** A password typed in the terminal, not shown. null when there is no terminal. */
function askHidden(question) {
  const stdin = process.stdin
  if (!stdin.isTTY) return Promise.resolve(null)
  process.stdout.write(question)
  return new Promise((resolveAnswer) => {
    let value = ''
    const finish = () => {
      stdin.removeListener('data', onData)
      stdin.setRawMode(false)
      stdin.pause()
      process.stdout.write('\n')
      resolveAnswer(value)
    }
    const onData = (chunk) => {
      for (const ch of chunk) {
        if (ch === '\r' || ch === '\n') return finish()
        if (ch === '\u0003') {
          stdin.setRawMode(false)
          process.stdout.write('\n')
          process.exit(130)
        }
        if (ch === '\u007f' || ch === '\b') value = value.slice(0, -1)
        else value += ch
      }
    }
    stdin.setRawMode(true)
    stdin.setEncoding('utf8')
    stdin.resume()
    stdin.on('data', onData)
  })
}
