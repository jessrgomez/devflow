/*
 * Shared by the Android build scripts (build-android-apk.mjs: DEV/UAT test builds,
 * build-android-release.mjs: release builds): the version, the Git state, the SDK's tools, reading an
 * APK or AAB back, and the local passwords that must never end up in one. No side effects on import.
 */
import { execFileSync } from 'node:child_process'
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { homedir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'
import { inflateRawSync } from 'node:zlib'

export const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
export const android = join(root, 'android')
export const windows = process.platform === 'win32'

/** android/version.properties (docs/release/versioning-policy.md): { versionName, versionCode }. */
export function readVersion() {
  const file = join(android, 'version.properties')
  const values = {}
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    const match = /^\s*([A-Za-z]+)\s*=\s*(.*?)\s*$/.exec(line)
    if (match && !line.trim().startsWith('#')) values[match[1]] = match[2]
  }
  if (!/^\d+\.\d+\.\d+$/.test(values.versionName ?? '')) throw new Error(`${file}: versionName must be MAJOR.MINOR.PATCH`)
  if (!/^[1-9]\d{0,9}$/.test(values.versionCode ?? '')) throw new Error(`${file}: versionCode must be a whole number from 1`)
  return { versionName: values.versionName, versionCode: Number(values.versionCode) }
}

export const git = (...args) => execFileSync('git', args, { cwd: root, encoding: 'utf8' }).trim()

/** Uncommitted changes: by content, not `git status` (cap sync rewrites two Gradle files with other line endings). */
export function hasChanges() {
  try {
    execFileSync('git', ['diff', '--quiet', 'HEAD', '--'], { cwd: root, stdio: 'ignore' })
  } catch {
    return true
  }
  return git('ls-files', '--others', '--exclude-standard').length > 0
}

/** The variables with ANDROID_HOME set when the SDK is in its usual place; and that SDK folder. */
export function androidSdk(env) {
  const result = { ...env }
  if (!result.ANDROID_HOME && !result.ANDROID_SDK_ROOT) {
    const sdk = windows ? join(result.LOCALAPPDATA ?? '', 'Android', 'Sdk') : join(result.HOME ?? '', 'Android', 'Sdk')
    if (existsSync(sdk)) result.ANDROID_HOME = sdk
  }
  return { env: result, sdk: result.ANDROID_HOME || result.ANDROID_SDK_ROOT }
}

/**
 * A build-tools program (aapt, apksigner, zipalign...) from the newest build-tools that has it, or null.
 * @returns {{ file: string, version: string } | null}
 */
export function findBuildTool(sdkDir, name) {
  const tools = sdkDir && join(sdkDir, 'build-tools')
  if (!tools || !existsSync(tools)) return null
  const versions = readdirSync(tools).sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
  const names = windows ? [`${name}.exe`, `${name}.bat`] : [name]
  for (const version of versions) {
    for (const candidate of names) {
      const file = join(tools, version, candidate)
      if (existsSync(file)) return { file, version }
    }
  }
  return null
}

/** Password, secret and token values in ~/.devflow/env/*.env (never printed), 8+ characters. */
export function localSecrets() {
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

/** The files in a zip (an APK or AAB): name → () => contents. Stored and deflated entries; no zip64. */
export function readZip(file) {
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
