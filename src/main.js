import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router/index.js'
import { setUpNativeApp } from './platform/nativeApp.js'
import { isNativeApp } from './platform/platform.js'
import { onForbidden, onUnauthorized } from './services/http.js'
import { useAuthStore } from './stores/authStore.js'
import { useLiveStore } from './stores/liveStore.js'
import { useWorkspaceStore } from './stores/workspaceStore.js'

import './assets/styles/tokens.css'
import './assets/styles/base.css'

// Android app: sign in with the app's tokens instead of a session cookie. Set before the router's
// first navigation, which checks the session (platform/deviceSession.js; not loaded in a browser).
if (isNativeApp()) {
  const { useDeviceSignIn } = await import('./platform/deviceSession.js')
  useDeviceSignIn()
}

const app = createApp(App)

app.use(createPinia())
app.use(router)

// The session ended (timed out, deactivated, or the password was changed on another
// device): an API call answered 401, or the live connection found out. Show the
// sign-in page and come back here afterwards. In the Android app also: offline access
// ran out, or the server ended the sign-in while the app was offline ('offline-expired').
function showSignInAfterSessionEnded(reason = 'expired') {
  const auth = useAuthStore()
  if (auth.isSignedIn) auth.markSessionEnded()
  useLiveStore().stop()
  const current = router.currentRoute.value
  if (current.meta.public) return
  router.push({ name: 'login', query: { redirect: current.fullPath, reason } })
}
onUnauthorized(() => showSignInAfterSessionEnded())
// The API refused something the screen offered: access was probably revoked or restricted since
// the permissions were loaded, so load them again (the layout then leaves pages no longer open).
onForbidden(() => useWorkspaceStore().refreshAccess())
useLiveStore().onSessionEnded(() => showSignInAfterSessionEnded())
useAuthStore().onSessionEnded(showSignInAfterSessionEnded)

// Android app: offline access follows what the server last confirmed (platform/offlineSnapshots.js),
// and the Meetings of the projects it allows are kept ahead of time (platform/meetingPrefetch.js).
if (isNativeApp()) {
  const { keepOfflineAccessUpToDate } = await import('./platform/offlineSnapshots.js')
  const { keepMeetingsPrefetched } = await import('./platform/meetingPrefetch.js')
  const prefetch = keepMeetingsPrefetched(useAuthStore(), useWorkspaceStore())
  keepOfflineAccessUpToDate(useAuthStore(), useWorkspaceStore(), { afterRemember: prefetch.maybeRun })
}

app.mount('#app')

// Android app only: the hardware back button (does nothing in a browser).
setUpNativeApp(router)
