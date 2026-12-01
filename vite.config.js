import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { androidBuildSettings } from './src/platform/serverUrl.js'

// The Spring Boot API (backend/). Requests to /api are passed through to it, so the
// browser sees one origin: the session cookie and CSRF token work without CORS.
const API_TARGET = process.env.DEVFLOW_API_URL || 'http://127.0.0.1:8080'

const apiProxy = {
  '/api': {
    target: API_TARGET,
    // X-Forwarded-* headers, so links the API builds (evidence downloads) point at this server.
    xfwd: true,
    // The live-updates WebSocket (/api/live) goes through the same proxy.
    ws: true,
  },
}

// The Android app's build (`vite build --mode android`): its own folder, with the API's address
// built in (DEVFLOW_ANDROID_API_URL) and its environment (DEVFLOW_ENV): unset for the local build
// (`npm run android:sync`), dev or uat for the DevFlow DEV / UAT apps (`npm run android:dev`,
// `android:uat`, scripts/build-android-apk.mjs), prod for the production app (`npm run android:release`,
// scripts/build-android-release.mjs), each in its own folder (dist-android-dev...). The UAT and
// production apps must be given their server (production: a public https:// one); the others default
// to the API on this computer as the Android emulator sees it (src/platform/serverUrl.js). Other builds: '' (the browser calls /api on its
// origin) and no environment (docs/environments/).

// The DevFlow Demo (`vite build --mode demo`, run by `npm run android:demo`; `vite --mode demo` to try
// it in a browser): mock data on the device, no server (src/demo/). Every other build gets '' and
// leaves the demo code out.
const DEMO_MODE = 'demo'
const DEMO_STUB = '\0devflow-demo-stub'

/**
 * Builds other than the demo: the demo's lazily loaded files (its server and components, behind
 * IS_DEMO, which is false there) resolve to an empty module, so not even an unused copy of them, or of
 * the mock data, ends up in the output.
 */
function leaveOutDemo() {
  return {
    name: 'devflow-leave-out-demo',
    enforce: 'pre',
    // `@/...` arrives here already resolved by the alias: match the file's path.
    resolveId: (source) =>
      /(^@|[\\/]src)[\\/](demo[\\/]mockServer\.js$|components[\\/]demo[\\/])/.test(source) ? DEMO_STUB : null,
    load: (id) => (id === DEMO_STUB ? 'export default null\nexport const handleDemoRequest = null\n' : null),
  }
}

/**
 * Android builds: devflow-build.json next to index.html, what this build was made for. Read back from
 * the APK by scripts/build-android-apk.mjs, which checks the right pages were packaged. No secrets:
 * the server address is in the app's code anyway.
 */
function androidBuildInfo(android) {
  const info = {
    environment: android.environment || 'local',
    apiUrl: android.apiUrl,
    version: process.env.DEVFLOW_APP_VERSION ?? '',
    commit: process.env.DEVFLOW_BUILD_COMMIT ?? '',
  }
  return {
    name: 'devflow-android-build-info',
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: 'devflow-build.json', source: `${JSON.stringify(info, null, 2)}\n` })
    },
  }
}

export default defineConfig(({ mode, command }) => {
  const android = mode === 'android' ? androidBuildSettings(process.env) : null
  return {
    plugins: [vue(), command === 'build' && mode !== DEMO_MODE && leaveOutDemo(), android && androidBuildInfo(android)],
    define: {
      'import.meta.env.VITE_APP_MODE': JSON.stringify(mode === DEMO_MODE ? DEMO_MODE : ''),
      'import.meta.env.VITE_ANDROID_API_URL': JSON.stringify(android ? android.apiUrl : ''),
      // src/config/environment.js: '' everywhere but the DevFlow DEV, UAT and production apps.
      'import.meta.env.VITE_APP_ENV': JSON.stringify(android ? android.environment : ''),
      'import.meta.env.VITE_APP_VERSION': JSON.stringify(android ? (process.env.DEVFLOW_APP_VERSION ?? '') : ''),
      'import.meta.env.VITE_BUILD_COMMIT': JSON.stringify(android ? (process.env.DEVFLOW_BUILD_COMMIT ?? '') : ''),
    },
    build: {
      outDir: android ? android.webDir : mode === DEMO_MODE ? 'dist-demo' : 'dist',
    },
    resolve: {
      alias: {
        // Lets us write `@/components/...` instead of long relative paths.
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      proxy: apiProxy,
      // `cap sync` copies the build into android/: not a reason to reload open pages.
      watch: { ignored: ['**/android/**'] },
    },
    preview: { proxy: apiProxy },
    // Unit tests ("npm test"): the pure logic and the services, in Node (no browser needed).
    test: {
      environment: 'node',
      include: ['src/**/*.test.js'],
    },
  }
})
