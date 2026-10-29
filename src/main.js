import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router/index.js'
import { onUnauthorized } from './services/http.js'
import { useAuthStore } from './stores/authStore.js'

import './assets/styles/tokens.css'
import './assets/styles/base.css'

const app = createApp(App)

app.use(createPinia())
app.use(router)

// The API answered 401: the session ended (timed out, deactivated, or the password
// was changed on another device). Show the sign-in page and come back here afterwards.
onUnauthorized(() => {
  const auth = useAuthStore()
  auth.markSessionEnded()
  const current = router.currentRoute.value
  if (current.meta.public) return
  router.push({ name: 'login', query: { redirect: current.fullPath, reason: 'expired' } })
})

app.mount('#app')
