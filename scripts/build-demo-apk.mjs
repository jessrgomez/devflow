/*
 * Builds the "DevFlow Demo" APK (`npm run android:demo`): the app with mock data and no server
 * (src/demo/), package com.jessrgomez.devflow.demo, so it installs next to DevFlow. Debug-signed, for
 * trying the screens only.
 *
 *   1. the demo build of the pages (vite --mode demo → dist-demo)
 *   2. copied into the Android project (DEVFLOW_DEMO=1 cap sync)
 *   3. the APK (gradlew assembleDebug -PdevflowDemo), moved to android/app/build/outputs/apk/demo/
 *   4. the real app's pages put back into the Android project (npm run android:sync), so the next
 *      normal APK isn't the demo
 */
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, mkdirSync, readFileSync, renameSync, statSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const windows = process.platform === 'win32'
const env = { ...process.env }
if (!env.ANDROID_HOME && !env.ANDROID_SDK_ROOT) {
  const sdk = windows ? join(env.LOCALAPPDATA ?? '', 'Android', 'Sdk') : join(env.HOME ?? '', 'Android', 'Sdk')
  if (existsSync(sdk)) env.ANDROID_HOME = sdk
}

function run(command, args, options = {}) {
  console.log(`\n> ${command} ${args.join(' ')}`)
  execFileSync(command, args, { cwd: root, stdio: 'inherit', shell: windows, env, ...options })
}

const VERSION = '1.0.0'
const output = join(root, 'android', 'app', 'build', 'outputs', 'apk')
const target = join(output, 'demo', `DevFlow-Demo-v${VERSION}-debug.apk`)

try {
  run('npx', ['vite', 'build', '--mode', 'demo'])
  run('npx', ['cap', 'sync', 'android'], { env: { ...env, DEVFLOW_DEMO: '1' } })
  const android = join(root, 'android')
  run(join(android, windows ? 'gradlew.bat' : 'gradlew'), ['assembleDebug', '-PdevflowDemo'], { cwd: android })
  mkdirSync(dirname(target), { recursive: true })
  // Moved, not copied: debug/app-debug.apk stays the real app's name only.
  renameSync(join(output, 'debug', 'app-debug.apk'), target)
} finally {
  // Whatever happened, the Android project gets the real app's pages back.
  run('npm', ['run', 'android:sync'], { env: { ...env, DEVFLOW_DEMO: '' } })
}

const sha256 = createHash('sha256').update(readFileSync(target)).digest('hex')
console.log(`\nDevFlow Demo APK: ${target}\n  ${statSync(target).size} bytes, SHA-256 ${sha256}`)
console.log('The Android project is back to the real app; rebuild it (gradlew assembleDebug) before installing DevFlow itself.')
