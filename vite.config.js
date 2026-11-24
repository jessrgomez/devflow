import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { checkServerUrl } from './src/platform/serverUrl.js'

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

// The Android app's build (`vite build --mode android`, run by `npm run android:sync`): its own
// folder, with the API's address built in (DEVFLOW_ANDROID_API_URL). Default: the API on this
// computer as the Android emulator sees it. Other builds: '' (the browser calls /api on its origin).
const EMULATOR_API_URL = 'http://10.0.2.2:8080'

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

export default defineConfig(({ mode, command }) => ({
  plugins: [vue(), command === 'build' && mode !== DEMO_MODE && leaveOutDemo()],
  define: {
    'import.meta.env.VITE_APP_MODE': JSON.stringify(mode === DEMO_MODE ? DEMO_MODE : ''),
    'import.meta.env.VITE_ANDROID_API_URL': JSON.stringify(
      mode === 'android'
        ? checkServerUrl('DEVFLOW_ANDROID_API_URL', process.env.DEVFLOW_ANDROID_API_URL || EMULATOR_API_URL)
        : '',
    ),
  },
  build: {
    outDir: { android: 'dist-android', [DEMO_MODE]: 'dist-demo' }[mode] ?? 'dist',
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
}))
