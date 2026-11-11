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

export default defineConfig(({ mode }) => ({
  plugins: [vue()],
  define: {
    'import.meta.env.VITE_ANDROID_API_URL': JSON.stringify(
      mode === 'android'
        ? checkServerUrl('DEVFLOW_ANDROID_API_URL', process.env.DEVFLOW_ANDROID_API_URL || EMULATOR_API_URL)
        : '',
    ),
  },
  build: {
    outDir: mode === 'android' ? 'dist-android' : 'dist',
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
