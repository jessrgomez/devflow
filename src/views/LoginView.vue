<script setup>
/*
 * Sign-in page (outside the app shell). The password is sent once to the API
 * over the same origin and never stored by the app; the API answers with a
 * session cookie the app can't read.
 */
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import FormField from '@/components/base/FormField.vue'
import EnvironmentBadge from '@/components/layout/EnvironmentBadge.vue'
import { getRoleMeta } from '@/constants/roles.js'
import { IS_DEMO } from '@/demo/demoMode.js'
import { isNativeApp } from '@/platform/platform.js'
import { safeRedirect } from '@/router/index.js'
import { isUnreachable } from '@/services/authService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { validateSignIn } from '@/utils/accountValidation.js'
import { SIGN_IN_MESSAGES, unreachableSignInMessage } from '@/utils/errorMessages.js'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const form = reactive({ email: '', password: '' })
const errors = ref({})
const formError = ref('')
const submitting = ref(false)
const showPassword = ref(false)

// The Android app, when the server couldn't be reached at start-up: it may still have a sign-in kept,
// so it can try again without the password (a browser reloads the page instead).
const canRetry = computed(() => isNativeApp() && isUnreachable(auth.error))
const retrying = ref(false)
async function retry() {
  retrying.value = true
  try {
    await auth.ensureSessionChecked({ maxAgeMs: 0 })
    if (auth.isSignedIn) await router.replace(safeRedirect(route.query.redirect))
  } finally {
    retrying.value = false
  }
}

// The Android app, server not reached: why offline access didn't open (authStore.offlineProblem).
const OFFLINE_EXPIRED = 'Your offline session has expired. Reconnect and sign in again.'
const OFFLINE_HELP = {
  none: { text: SIGN_IN_MESSAGES.offline },
  expired: { text: OFFLINE_EXPIRED },
  'no-lock': {
    text: 'To use DevFlow offline, set up a screen lock on this phone (PIN, pattern, password or fingerprint), then sign in while online.',
  },
  cancelled: { text: 'Unlock with your phone’s screen lock to use DevFlow offline.', unlock: true },
  failed: { text: 'Your phone couldn’t confirm it’s you. Unlock again to use DevFlow offline.', unlock: true },
}
// No sign-in kept on the phone: the server isn't even asked, so the phone's own network status tells
// whether signing in can work now.
const networkDown = ref(typeof navigator !== 'undefined' && navigator.onLine === false)
const updateNetwork = () => {
  networkDown.value = navigator.onLine === false
}
onMounted(() => {
  window.addEventListener('online', updateNetwork)
  window.addEventListener('offline', updateNetwork)
})
onBeforeUnmount(() => {
  window.removeEventListener('online', updateNetwork)
  window.removeEventListener('offline', updateNetwork)
})
const offlineHelp = computed(() => {
  if (!isNativeApp() || route.query.reason === 'offline-expired') return null
  if (canRetry.value) {
    // No offline access here: no network, or a network but the server doesn't answer.
    if (auth.offlineProblem === 'none') return { text: unreachableSignInMessage(!networkDown.value) }
    return OFFLINE_HELP[auth.offlineProblem] ?? null
  }
  return networkDown.value ? OFFLINE_HELP.none : null
})
const unlocking = ref(false)
async function unlockOffline() {
  unlocking.value = true
  try {
    await auth.openOffline()
    if (auth.isSignedIn) await router.replace(safeRedirect(route.query.redirect))
  } finally {
    unlocking.value = false
  }
}

const NOTICES = {
  'signed-out': { tone: 'info', text: 'You signed out.' },
  expired: { tone: 'info', text: 'Your session ended. Sign in again to continue where you left off.' },
  'offline-expired': { tone: 'info', text: OFFLINE_EXPIRED },
}
const notice = computed(() => NOTICES[route.query.reason] ?? null)

/*
 * DEMO DATA: the demo accounts from the backend's "demo" profile
 * (backend/src/main/resources/db/demo). Hidden unless you ask for them in
 * development (VITE_SHOW_DEMO_ACCOUNTS=true, e.g. in .env.local), and never
 * shown in a production build, where import.meta.env.DEV is false.
 */
const showDemoAccounts = import.meta.env.DEV && import.meta.env.VITE_SHOW_DEMO_ACCOUNTS === 'true'
// Only in the development server: a built app (import.meta.env.DEV false) doesn't even contain it.
const DEMO_PASSWORD = import.meta.env.DEV ? 'DevFlow-demo-2026' : ''
const DEMO_ACCOUNTS = [
  { name: 'Daniel Okafor', email: 'daniel.okafor@devflow.example', role: 'admin' },
  { name: 'Sofia Alvarez', email: 'sofia.alvarez@devflow.example', role: 'manager' },
  { name: 'Alex Rivera', email: 'alex.rivera@devflow.example', role: 'member' },
  { name: 'Hana Kim', email: 'hana.kim@devflow.example', role: 'viewer' },
]

function fillDemoAccount(account) {
  form.email = account.email
  form.password = DEMO_PASSWORD
  errors.value = {}
  formError.value = ''
}

// DevFlow Demo build only (src/demo/): its sign-in hint and "Enter Demo". Not in any other build.
const DemoSignIn = IS_DEMO ? defineAsyncComponent(() => import('@/components/demo/DemoSignIn.vue')) : null
function enterDemo(credentials) {
  Object.assign(form, credentials)
  handleSubmit()
}

async function focusFirstError() {
  await nextTick()
  const field = ['email', 'password'].find((name) => errors.value[name])
  if (field) document.getElementById(`login-${field}`)?.focus()
}

// Android app: someone else's unsent changes are on the phone, and signing in deletes them (Step 8
// policy): the sign-in stops and asks first. { count, email } while the question is on screen.
const othersUnsent = ref(null)

async function handleSubmit({ discardOthersChanges = false } = {}) {
  formError.value = ''
  errors.value = validateSignIn(form)
  if (Object.keys(errors.value).length) {
    await focusFirstError()
    return
  }
  // Confirmed for one account only: another email asks again.
  const confirmed = discardOthersChanges === true && othersUnsent.value?.email === form.email.trim()
  if (othersUnsent.value && othersUnsent.value.email !== form.email.trim()) othersUnsent.value = null

  submitting.value = true
  try {
    await auth.signIn(form.email, form.password, { discardOthersChanges: confirmed })
    othersUnsent.value = null
    await router.replace(safeRedirect(route.query.redirect))
  } catch (err) {
    if (err.code === 'others_unsent_changes') {
      othersUnsent.value = { count: err.count, message: err.message, email: form.email.trim() }
      return // the password stays, to go ahead
    }
    othersUnsent.value = null
    form.password = ''
    if (err.status === 400 && Object.keys(err.errors ?? {}).length) {
      errors.value = err.errors
      await focusFirstError()
    } else {
      // The app with no sign-in it could open offline: say why signing in needs the server.
      formError.value = isNativeApp() && isUnreachable(err) ? unreachableSignInMessage(!networkDown.value) : err.message
      await nextTick()
      document.getElementById('login-password')?.focus()
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <aside class="login-brand" aria-hidden="true">
      <div class="login-brand__logo">
        <svg viewBox="0 0 32 32" class="login-brand__mark">
          <rect width="32" height="32" rx="8" fill="#13243d" />
          <path d="M9 10h6.5a6 6 0 0 1 0 12H9z" fill="none" stroke="#0080D3" stroke-width="3" stroke-linejoin="round" />
          <circle cx="22.5" cy="10" r="2.5" fill="#00BCB3" />
        </svg>
        DevFlow
      </div>
      <p class="login-brand__tagline">Tasks, bugs, tests and team conversations in one workspace.</p>
      <ul role="list" class="login-brand__points">
        <li><AppIcon name="kanban" :size="18" /> Plan work on project boards</li>
        <li><AppIcon name="qa" :size="18" /> Run tests and hand failures to developers</li>
        <li><AppIcon name="chat" :size="18" /> Talk about work right next to it</li>
      </ul>
    </aside>

    <main class="login-main">
      <div class="login-card">
        <div class="login-card__logo" aria-hidden="true">
          <svg viewBox="0 0 32 32" width="36" height="36">
            <rect width="32" height="32" rx="8" fill="#0A1729" />
            <path d="M9 10h6.5a6 6 0 0 1 0 12H9z" fill="none" stroke="#0080D3" stroke-width="3" stroke-linejoin="round" />
            <circle cx="22.5" cy="10" r="2.5" fill="#00BCB3" />
          </svg>
        </div>
        <EnvironmentBadge class="login-card__environment" />
        <h1 class="login-card__title">Sign in to DevFlow</h1>
        <p class="login-card__subtitle">Use the email and password your workspace admin gave you.</p>

        <p v-if="notice && !formError" class="login-notice" role="status">
          <AppIcon name="flag" :size="16" />
          {{ notice.text }}
        </p>
        <div v-if="auth.error && !formError" class="form-alert" role="alert">
          <AppIcon name="alert" :size="16" />
          <span>{{ auth.error.message }}</span>
          <button
            v-if="canRetry"
            type="button"
            class="btn btn--secondary btn--sm form-alert__action"
            :disabled="retrying || unlocking"
            @click="retry"
          >
            {{ retrying ? 'Trying…' : 'Try again' }}
          </button>
        </div>
        <div v-if="offlineHelp && !formError" class="form-alert form-alert--info" role="status">
          <AppIcon name="wifi-off" :size="16" />
          <span>{{ offlineHelp.text }}</span>
          <button
            v-if="offlineHelp.unlock"
            type="button"
            class="btn btn--secondary btn--sm form-alert__action"
            :disabled="unlocking || retrying"
            @click="unlockOffline"
          >
            {{ unlocking ? 'Unlocking…' : 'Unlock' }}
          </button>
        </div>
        <div v-if="formError" class="form-alert" role="alert">
          <AppIcon name="alert" :size="16" />
          <span>{{ formError }}</span>
        </div>
        <div v-if="othersUnsent" class="form-alert login-unsent" role="alert">
          <AppIcon name="alert" :size="16" />
          <div class="login-unsent__body">
            <span>
              {{ othersUnsent.message }} To send them, the person who made them signs in on this phone instead.
            </span>
            <div class="login-unsent__actions">
              <button
                type="button"
                class="btn btn--secondary btn--sm"
                :disabled="submitting"
                @click="handleSubmit({ discardOthersChanges: true })"
              >
                {{ othersUnsent.count === 1 ? 'Delete it and sign in' : 'Delete them and sign in' }}
              </button>
              <button type="button" class="btn btn--ghost btn--sm" :disabled="submitting" @click="othersUnsent = null">
                Cancel
              </button>
            </div>
          </div>
        </div>

        <form novalidate class="login-form" @submit.prevent="handleSubmit">
          <FormField id="login-email" label="Email" :error="errors.email">
            <template #default="{ describedBy, invalid }">
              <input
                id="login-email"
                v-model="form.email"
                class="form-control"
                type="email"
                name="email"
                autocomplete="username"
                inputmode="email"
                autocapitalize="none"
                spellcheck="false"
                autofocus
                :disabled="submitting"
                :aria-describedby="describedBy"
                :aria-invalid="invalid"
              />
            </template>
          </FormField>

          <FormField id="login-password" label="Password" :error="errors.password">
            <template #default="{ describedBy, invalid }">
              <div class="password-input">
                <input
                  id="login-password"
                  v-model="form.password"
                  class="form-control"
                  :type="showPassword ? 'text' : 'password'"
                  name="password"
                  autocomplete="current-password"
                  :disabled="submitting"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
                <button
                  type="button"
                  class="password-input__toggle"
                  :aria-pressed="showPassword"
                  :disabled="submitting"
                  @click="showPassword = !showPassword"
                >
                  {{ showPassword ? 'Hide' : 'Show' }}<span class="visually-hidden"> password</span>
                </button>
              </div>
            </template>
          </FormField>

          <button type="submit" class="btn btn--primary login-form__submit" :disabled="submitting">
            {{ submitting ? 'Signing in…' : 'Sign in' }}
          </button>
        </form>

        <p class="login-card__help">Forgot your password? Ask a workspace admin to reset it.</p>

        <component :is="DemoSignIn" v-if="DemoSignIn" :disabled="submitting" @enter="enterDemo" />

        <section v-if="showDemoAccounts" class="demo-accounts" aria-labelledby="demo-accounts-title">
          <h2 id="demo-accounts-title" class="demo-accounts__title">
            <BaseBadge tone="amber" dot>Demo data</BaseBadge>
            Demo accounts (development only)
          </h2>
          <p class="demo-accounts__hint">
            Password for all: <code>{{ DEMO_PASSWORD }}</code>. Choose one to fill in the form.
          </p>
          <ul role="list" class="demo-accounts__list">
            <li v-for="account in DEMO_ACCOUNTS" :key="account.email">
              <button type="button" class="demo-account" :disabled="submitting" @click="fillDemoAccount(account)">
                <span class="demo-account__name">{{ account.name }}</span>
                <BaseBadge :tone="getRoleMeta(account.role).tone">{{ getRoleMeta(account.role).label }}</BaseBadge>
              </button>
            </li>
          </ul>
        </section>
      </div>
    </main>
  </div>
</template>

<style scoped>
.login-page {
  display: grid;
  min-height: 100vh;
  min-height: 100dvh;
  background: var(--color-bg-app);
}

/* ---------- Brand panel (wide screens) ---------- */
.login-brand {
  display: none;
}

@media (min-width: 960px) {
  .login-page {
    grid-template-columns: minmax(360px, 2fr) 3fr;
  }

  .login-brand {
    display: flex;
    flex-direction: column;
    justify-content: center;
    gap: var(--space-6);
    padding: var(--space-12);
    background: var(--color-brand-navy);
    color: var(--sidebar-text);
  }
}

.login-brand__logo {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  color: #fff;
  font-size: var(--text-2xl);
  font-weight: var(--weight-bold);
}

.login-brand__mark {
  width: 40px;
  height: 40px;
}

.login-brand__tagline {
  max-width: 32ch;
  color: #fff;
  font-size: var(--text-xl);
  line-height: 1.4;
}

.login-brand__points {
  display: grid;
  gap: var(--space-3);
  margin: 0;
}

.login-brand__points li {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.login-brand__points :deep(.app-icon) {
  color: var(--color-brand-teal);
}

/* ---------- Form card ---------- */
.login-main {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-8) var(--space-4);
}

.login-card {
  width: min(420px, 100%);
  padding: var(--space-8);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-sm);
}

.login-card__logo {
  margin-bottom: var(--space-4);
}

@media (min-width: 960px) {
  .login-card__logo {
    display: none;
  }
}

.login-card__environment {
  margin-bottom: var(--space-2);
}

.login-card__title {
  font-size: var(--text-2xl);
  font-weight: var(--weight-bold);
}

.login-card__subtitle {
  margin: var(--space-1) 0 var(--space-5);
  color: var(--color-text-secondary);
}

.login-notice {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-primary-50);
  color: var(--tone-blue-fg);
  font-size: var(--text-sm);
}

.login-form {
  display: grid;
  gap: var(--space-4);
}

.password-input {
  position: relative;
}

.password-input .form-control {
  padding-right: 64px;
}

.password-input__toggle {
  position: absolute;
  top: 50%;
  right: 6px;
  padding: 4px 8px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-link);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  transform: translateY(-50%);
}

.password-input__toggle:hover:not(:disabled) {
  background: var(--color-primary-50);
}

.login-form__submit {
  width: 100%;
  min-height: 42px;
  margin-top: var(--space-1);
}

.login-card__help {
  margin-top: var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  text-align: center;
}

/* ---------- Demo accounts (development builds only) ---------- */
.demo-accounts {
  margin-top: var(--space-6);
  padding-top: var(--space-5);
  border-top: 1px dashed var(--color-border-strong);
}

.demo-accounts__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.demo-accounts__hint {
  margin: var(--space-2) 0 var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.demo-accounts__hint code {
  padding: 1px 6px;
  border-radius: var(--radius-sm);
  background: var(--color-gray-100);
  color: var(--color-text);
  font-family: var(--font-mono);
}

.demo-accounts__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
}

.demo-account {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  text-align: left;
}

.demo-account:hover:not(:disabled) {
  border-color: var(--color-primary-500);
  background: var(--color-primary-50);
}

.demo-account__name {
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

@media (max-width: 479px) {
  .login-card {
    padding: var(--space-6) var(--space-4);
  }
}

.login-unsent__body {
  display: grid;
  gap: var(--space-2);
}

.login-unsent__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}
</style>
