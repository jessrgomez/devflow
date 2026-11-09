import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router/index.js'
import { setUpNativeApp } from './platform/nativeApp.js'
import { onForbidden, onUnauthorized } from './services/http.js'
import { useAuthStore } from './stores/authStore.js'
import { useLiveStore } from './stores/liveStore.js'
import { useWorkspaceStore } from './stores/workspaceStore.js'

import './assets/styles/tokens.css'
import './assets/styles/base.css'

const app = createApp(App)

app.use(createPinia())
app.use(router)

// The session ended (timed out, deactivated, or the password was changed on another
// device): an API call answered 401, or the live connection found out. Show the
// sign-in page and come back here afterwards.
function showSignInAfterSessionEnded() {
  const auth = useAuthStore()
  auth.markSessionEnded()
  useLiveStore().stop()
  const current = router.currentRoute.value
  if (current.meta.public) return
  router.push({ name: 'login', query: { redirect: current.fullPath, reason: 'expired' } })
}
onUnauthorized(showSignInAfterSessionEnded)
// The API refused something the screen offered: access was probably revoked or restricted since
// the permissions were loaded, so load them again (the layout then leaves pages no longer open).
onForbidden(() => useWorkspaceStore().refreshAccess())
useLiveStore().onSessionEnded(showSignInAfterSessionEnded)

app.mount('#app')

// Android app only: the hardware back button (does nothing in a browser).
setUpNativeApp(router)
