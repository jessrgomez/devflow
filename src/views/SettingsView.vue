<script setup>
/*
 * Settings (step 4d). Every section is checked again by the API:
 *   Profile, Notifications, Password & security  everyone, for themselves
 *   Projects   the projects whose settings this person may change (settings.manage_project:
 *              admins, managers on the project, its Project Manager)
 *   Workspace  admins (settings.manage_system): name, session timeout and the security overview
 * The section is in the URL (?section=), so it can be linked; one you can't open shows Profile.
 */
import { computed, defineAsyncComponent, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import FormField from '@/components/base/FormField.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import AppBuildInfo from '@/components/layout/AppBuildInfo.vue'
import ChangePasswordDialog from '@/components/layout/ChangePasswordDialog.vue'
import { usePermissions } from '@/composables/usePermissions.js'
import { PERMISSIONS, PROJECT_PERMISSIONS, getRoleMeta } from '@/constants/roles.js'
import { IS_DEMO } from '@/demo/demoMode.js'
import { isNativeApp } from '@/platform/platform.js'
import * as authService from '@/services/authService.js'
import * as settingsService from '@/services/settingsService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { PROJECT_COLORS, PROJECT_DESCRIPTION_MAX, PROJECT_NAME_MAX, PROJECT_NAME_MIN } from '@/utils/projectValidation.js'
import { MEETING_URL_MAX } from '@/utils/meetingLink.js'
import { validateCallLink } from '@/utils/meetingValidation.js'

const route = useRoute()
const auth = useAuthStore()
const workspace = useWorkspaceStore()
const toast = useToastStore()
const perms = usePermissions()

const manageableProjects = computed(() =>
  workspace.projects.filter((project) => perms.canIn(PROJECT_PERMISSIONS.MANAGE_PROJECT_SETTINGS, project)),
)
const canManageSystem = computed(() => perms.can(PERMISSIONS.MANAGE_SYSTEM_SETTINGS))

// DevFlow Demo build only: switch role, preview states, reset the demo data. Not in any other build.
const DemoPanel = IS_DEMO ? defineAsyncComponent(() => import('@/components/demo/DemoPanel.vue')) : null

const sections = computed(() =>
  [
    { key: 'profile', label: 'Profile', icon: 'users' },
    { key: 'notifications', label: 'Notifications', icon: 'bell' },
    { key: 'security', label: 'Password & security', icon: 'shield' },
    manageableProjects.value.length > 0 && { key: 'projects', label: 'Projects', icon: 'folder' },
    canManageSystem.value && { key: 'workspace', label: 'Workspace', icon: 'settings' },
    DemoPanel && { key: 'demo', label: 'Demo', icon: 'play' },
  ].filter(Boolean),
)
const section = computed(() => sections.value.find((item) => item.key === route.query.section)?.key ?? 'profile')

/** Field errors from an ApiError ({ errors: { field: message } }), or a general message. */
function apiErrors(err) {
  return { fields: err?.errors ?? {}, message: Object.keys(err?.errors ?? {}).length ? '' : err?.message || 'Something went wrong.' }
}

// ---------- Profile ----------
const profile = reactive({ name: '', title: '', avatarColor: '' })
const profileErrors = ref({})
const profileMessage = ref('')
const savingProfile = ref(false)
watch(
  () => auth.user,
  (user) => {
    if (!user) return
    profile.name = user.name
    profile.title = user.title ?? ''
    profile.avatarColor = user.avatarColor
  },
  { immediate: true },
)
const profileDirty = computed(
  () =>
    auth.user &&
    (profile.name !== auth.user.name || profile.title !== (auth.user.title ?? '') || profile.avatarColor !== auth.user.avatarColor),
)
const previewUser = computed(() => ({ ...auth.user, name: profile.name || auth.user?.name, avatarColor: profile.avatarColor }))

async function saveProfile() {
  savingProfile.value = true
  profileErrors.value = {}
  profileMessage.value = ''
  try {
    await settingsService.updateProfile({ name: profile.name, title: profile.title, avatarColor: profile.avatarColor })
    await auth.refreshSession()
    toast.success('Your profile is saved.')
  } catch (err) {
    ;({ fields: profileErrors.value, message: profileMessage.value } = apiErrors(err))
  } finally {
    savingProfile.value = false
  }
}

// ---------- Notifications ----------
const NOTIFICATION_KINDS = [
  { key: 'assigned', label: 'Work assigned to me', hint: 'A task or bug is given to you.' },
  { key: 'mentions', label: 'Mentions', hint: 'Someone @mentions you in a channel or a ticket discussion.' },
  { key: 'discussions', label: 'Replies on my work', hint: 'Someone replies in the discussion of a task or bug you’re assigned.' },
  { key: 'bugUpdates', label: 'Bug updates', hint: 'A bug you reported or work on moves through triage, the fix and QA.' },
  {
    key: 'meetings',
    label: 'Meetings and calls',
    hint: 'You’re invited to a meeting, it changes or is cancelled, a reminder 10 minutes before it starts, your task is linked to a meeting, files are attached to one, its minutes are published, and what meetings ask of you (a blocker to unblock, an approved bug decision, a readiness assessment, an action item).',
  },
]
const preferences = ref(null)
const savedPreferences = ref('')
const preferencesError = ref('')
const savingPreferences = ref(false)
async function loadPreferences() {
  preferencesError.value = ''
  try {
    preferences.value = await settingsService.fetchPreferences()
    savedPreferences.value = JSON.stringify(preferences.value)
  } catch (err) {
    preferencesError.value = err?.message || 'Your notification settings couldn’t be loaded.'
  }
}
async function savePreferences() {
  savingPreferences.value = true
  preferencesError.value = ''
  try {
    preferences.value = await settingsService.updatePreferences(preferences.value)
    savedPreferences.value = JSON.stringify(preferences.value)
    toast.success('Your notification settings are saved.')
  } catch (err) {
    preferencesError.value = err?.message || 'They couldn’t be saved. Please try again.'
  } finally {
    savingPreferences.value = false
  }
}

// ---------- Password & security ----------
const passwordDialogOpen = ref(false)
const sessionHours = computed(() => Math.round((workspace.settings?.sessionTimeoutMinutes ?? 480) / 60))
// In the Android app this phone stays signed in; from a browser, every phone is signed out.
const inApp = isNativeApp()
const signingOutDevices = ref(false)

async function signOutOtherDevices() {
  signingOutDevices.value = true
  try {
    const { signedOut } = await authService.signOutOtherDevices()
    const phones = `${signedOut} ${signedOut === 1 ? 'phone' : 'phones'}`
    toast.success(signedOut ? `Signed out ${phones}.` : `No ${inApp ? 'other ' : ''}phones were signed in.`)
  } catch (err) {
    toast.error(err.message)
  } finally {
    signingOutDevices.value = false
  }
}

// ---------- Projects ----------
const selectedProjectId = ref('')
const projectForm = reactive({ name: '', description: '', color: '', meetingUrl: '' })
const projectErrors = ref({})
const projectMessage = ref('')
const savingProject = ref(false)
const selectedProject = computed(
  () => manageableProjects.value.find((project) => project.id === selectedProjectId.value) ?? manageableProjects.value[0] ?? null,
)
watch(
  selectedProject,
  (project) => {
    if (!project) return
    selectedProjectId.value = project.id
    projectForm.name = project.name
    projectForm.description = project.description ?? ''
    projectForm.color = project.color
    projectForm.meetingUrl = project.meetingUrl ?? ''
    projectErrors.value = {}
    projectMessage.value = ''
  },
  { immediate: true },
)
const projectDirty = computed(
  () =>
    selectedProject.value &&
    (projectForm.name !== selectedProject.value.name ||
      projectForm.description !== (selectedProject.value.description ?? '') ||
      projectForm.color !== selectedProject.value.color ||
      projectForm.meetingUrl.trim() !== (selectedProject.value.meetingUrl ?? '')),
)
async function saveProject() {
  projectErrors.value = {}
  projectMessage.value = ''
  const callLinkProblem = validateCallLink(projectForm.meetingUrl)
  if (callLinkProblem) {
    projectErrors.value = { meetingUrl: callLinkProblem }
    return
  }
  savingProject.value = true
  try {
    const meetingUrl = projectForm.meetingUrl.trim()
    await workspace.updateProject(selectedProject.value.id, {
      name: projectForm.name.trim(),
      description: projectForm.description.trim(),
      color: projectForm.color,
      // Only when it changed: the call link is the project settings' alone (settings.manage_project).
      ...(meetingUrl !== (selectedProject.value.meetingUrl ?? '') ? { meetingUrl: meetingUrl || null } : {}),
    })
    toast.success(`${projectForm.name.trim()} is saved.`)
  } catch (err) {
    ;({ fields: projectErrors.value, message: projectMessage.value } = apiErrors(err))
  } finally {
    savingProject.value = false
  }
}

// ---------- Workspace (admins) ----------
const system = ref(null)
const systemForm = reactive({ workspaceName: '', sessionTimeoutMinutes: 480 })
const systemErrors = ref({})
const systemMessage = ref('')
const savingSystem = ref(false)
async function loadSystem() {
  systemMessage.value = ''
  try {
    system.value = await settingsService.fetchSystemSettings()
    systemForm.workspaceName = system.value.name
    systemForm.sessionTimeoutMinutes = system.value.sessionTimeoutMinutes
  } catch (err) {
    systemMessage.value = err?.message || 'The workspace settings couldn’t be loaded.'
  }
}
const systemDirty = computed(
  () =>
    system.value &&
    (systemForm.workspaceName !== system.value.name || systemForm.sessionTimeoutMinutes !== system.value.sessionTimeoutMinutes),
)
async function saveSystem() {
  savingSystem.value = true
  systemErrors.value = {}
  systemMessage.value = ''
  try {
    system.value = await settingsService.updateSystemSettings({ ...systemForm })
    workspace.settings = { name: system.value.name, sessionTimeoutMinutes: system.value.sessionTimeoutMinutes }
    toast.success('The workspace settings are saved. The session timeout applies from the next sign-in.')
  } catch (err) {
    ;({ fields: systemErrors.value, message: systemMessage.value } = apiErrors(err))
  } finally {
    savingSystem.value = false
  }
}
const hoursLabel = (minutes) => `${minutes / 60} ${minutes === 60 ? 'hour' : 'hours'}`
const securityFacts = computed(() => {
  const s = system.value?.security
  if (!s) return []
  return [
    { label: 'Passwords', value: `${s.passwordMinLength}–${s.passwordMaxLength} characters, not the person’s email`, ok: true },
    { label: 'Sign-in attempts', value: `Paused for ${s.loginLockMinutes} minutes after ${s.loginMaxFailures} wrong passwords`, ok: true },
    { label: 'Forged requests (CSRF)', value: s.csrfProtection ? 'Blocked: every change needs the session’s token' : 'Off', ok: s.csrfProtection },
    {
      label: 'Secure cookies',
      value: s.secureCookies ? 'On: sessions only travel over HTTPS' : 'Off: turn on DEVFLOW_SECURE_COOKIES once the app is served over HTTPS',
      ok: s.secureCookies,
    },
    { label: 'Account removal', value: `Only after ${s.accountRemovalDays} days deactivated, by an admin, and restorable`, ok: true },
    { label: 'GitHub webhook', value: s.githubWebhookConfigured ? 'Signed with a secret' : 'Not set up', ok: s.githubWebhookConfigured },
    { label: 'CI deployments', value: s.deployTokenConfigured ? 'Need the deploy token' : 'Not set up', ok: s.deployTokenConfigured },
  ]
})
function formatWhen(iso) {
  return iso ? new Date(iso).toLocaleString() : 'never'
}

// Load what the open section needs.
watch(
  section,
  (key) => {
    if (key === 'notifications' && !preferences.value) loadPreferences()
    if (key === 'workspace' && !system.value) loadSystem()
  },
  { immediate: true },
)
</script>

<template>
  <div class="settings-page">
    <PageHeader title="Settings" subtitle="Your profile and notifications, and the settings you look after." />

    <div class="settings-page__layout">
      <nav class="settings-nav" aria-label="Settings sections">
        <RouterLink
          v-for="item in sections"
          :key="item.key"
          :to="{ query: item.key === 'profile' ? {} : { section: item.key } }"
          class="settings-nav__link"
          :aria-current="section === item.key ? 'page' : undefined"
        >
          <AppIcon :name="item.icon" :size="16" />
          {{ item.label }}
        </RouterLink>
      </nav>

      <div class="settings-page__content">
        <!-- ---------- Profile ---------- -->
        <BasePanel v-if="section === 'profile'" title="Profile" subtitle="How others see you across DevFlow.">
          <form class="settings-form" novalidate @submit.prevent="saveProfile">
            <div v-if="profileMessage" class="form-alert" role="alert">
              <AppIcon name="alert" :size="16" />
              <span>{{ profileMessage }}</span>
            </div>
            <div class="profile-preview">
              <BaseAvatar :user="previewUser" :size="48" decorative />
              <div>
                <p class="profile-preview__name">{{ profile.name || auth.user?.name }}</p>
                <p class="profile-preview__meta">
                  {{ auth.user?.email }} · {{ getRoleMeta(auth.user?.role).label }}
                </p>
              </div>
            </div>
            <FormField id="settings-name" label="Name" :error="profileErrors.name" required>
              <template #default="{ describedBy, invalid }">
                <input
                  id="settings-name"
                  v-model="profile.name"
                  class="form-control"
                  autocomplete="name"
                  maxlength="80"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
            <FormField id="settings-title" label="Job title" :error="profileErrors.title">
              <template #default="{ describedBy, invalid }">
                <input
                  id="settings-title"
                  v-model="profile.title"
                  class="form-control"
                  autocomplete="organization-title"
                  maxlength="80"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
            <fieldset class="color-field">
              <legend class="field-legend">Avatar color</legend>
              <div class="color-field__options">
                <label v-for="color in PROJECT_COLORS" :key="color.value" class="color-field__option">
                  <input v-model="profile.avatarColor" type="radio" name="avatar-color" :value="color.value" />
                  <span class="color-field__swatch" :style="{ backgroundColor: color.value }" aria-hidden="true" />
                  <span class="visually-hidden">{{ color.label }}</span>
                </label>
              </div>
              <p v-if="profileErrors.avatarColor" class="settings-form__error">{{ profileErrors.avatarColor }}</p>
            </fieldset>
            <p class="settings-form__note">
              Your email and workspace role are changed by an admin in Team &amp; roles.
            </p>
            <div class="settings-form__actions">
              <button type="submit" class="btn btn--primary" :disabled="savingProfile || !profileDirty">
                {{ savingProfile ? 'Saving…' : 'Save profile' }}
              </button>
            </div>
          </form>
        </BasePanel>

        <!-- ---------- Notifications ---------- -->
        <BasePanel
          v-else-if="section === 'notifications'"
          title="Notifications"
          subtitle="Choose what reaches your bell. Turned-off kinds aren’t created at all."
        >
          <div v-if="preferencesError" class="form-alert" role="alert">
            <AppIcon name="alert" :size="16" />
            <span>{{ preferencesError }}</span>
          </div>
          <form v-if="preferences" class="settings-form" @submit.prevent="savePreferences">
            <ul role="list" class="toggle-list">
              <li v-for="kind in NOTIFICATION_KINDS" :key="kind.key">
                <label class="toggle-list__item">
                  <input v-model="preferences[kind.key]" type="checkbox" :name="`notify-${kind.key}`" />
                  <span>
                    <span class="toggle-list__label">{{ kind.label }}</span>
                    <span class="toggle-list__hint">{{ kind.hint }}</span>
                  </span>
                </label>
              </li>
            </ul>
            <div class="settings-form__actions">
              <button
                type="submit"
                class="btn btn--primary"
                :disabled="savingPreferences || JSON.stringify(preferences) === savedPreferences"
              >
                {{ savingPreferences ? 'Saving…' : 'Save notifications' }}
              </button>
            </div>
          </form>
          <p v-else-if="!preferencesError" class="settings-form__note">Loading…</p>
        </BasePanel>

        <!-- ---------- Password & security ---------- -->
        <BasePanel v-else-if="section === 'security'" title="Password & security">
          <dl class="facts">
            <div class="facts__row">
              <dt>Password</dt>
              <dd>
                10–64 characters, and not your email. Changing it signs you out everywhere else.
                <button type="button" class="btn btn--secondary btn--sm facts__action" @click="passwordDialogOpen = true">
                  <AppIcon name="lock" :size="14" />
                  Change password
                </button>
              </dd>
            </div>
            <div class="facts__row">
              <dt>Sessions</dt>
              <dd>You’re signed out after {{ sessionHours }} {{ sessionHours === 1 ? 'hour' : 'hours' }} without any activity.</dd>
            </div>
            <div class="facts__row">
              <dt>Android app</dt>
              <dd>
                Phones stay signed in for up to 30 days, as long as they’re used at least once a week. Lost one?
                Sign {{ inApp ? 'the others' : 'them' }} out here.
                <button
                  type="button"
                  class="btn btn--secondary btn--sm facts__action"
                  :disabled="signingOutDevices"
                  @click="signOutOtherDevices"
                >
                  <AppIcon name="lock" :size="14" />
                  {{ signingOutDevices ? 'Signing out…' : inApp ? 'Sign out other phones' : 'Sign out all phones' }}
                </button>
              </dd>
            </div>
            <div class="facts__row">
              <dt>Your access</dt>
              <dd>
                {{ getRoleMeta(auth.user?.role).label }}: {{ getRoleMeta(auth.user?.role).description }}
              </dd>
            </div>
          </dl>
        </BasePanel>

        <!-- ---------- Projects ---------- -->
        <BasePanel
          v-else-if="section === 'projects'"
          title="Project settings"
          subtitle="The details of the projects you look after."
        >
          <form v-if="selectedProject" class="settings-form" novalidate @submit.prevent="saveProject">
            <div v-if="manageableProjects.length > 1" class="settings-form__field">
              <label for="settings-project" class="field-legend">Project</label>
              <select id="settings-project" v-model="selectedProjectId" class="form-control">
                <option v-for="project in manageableProjects" :key="project.id" :value="project.id">
                  {{ project.name }} ({{ project.key }})
                </option>
              </select>
            </div>
            <div v-if="projectMessage" class="form-alert" role="alert">
              <AppIcon name="alert" :size="16" />
              <span>{{ projectMessage }}</span>
            </div>
            <FormField id="settings-project-name" label="Name" :error="projectErrors.name" required>
              <template #default="{ describedBy, invalid }">
                <input
                  id="settings-project-name"
                  v-model="projectForm.name"
                  class="form-control"
                  :minlength="PROJECT_NAME_MIN"
                  :maxlength="PROJECT_NAME_MAX"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
            <FormField id="settings-project-description" label="Description" :error="projectErrors.description">
              <template #default="{ describedBy, invalid }">
                <textarea
                  id="settings-project-description"
                  v-model="projectForm.description"
                  class="form-control"
                  rows="3"
                  :maxlength="PROJECT_DESCRIPTION_MAX"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
            <fieldset class="color-field">
              <legend class="field-legend">Color</legend>
              <div class="color-field__options">
                <label v-for="color in PROJECT_COLORS" :key="color.value" class="color-field__option">
                  <input v-model="projectForm.color" type="radio" name="project-color" :value="color.value" />
                  <span class="color-field__swatch" :style="{ backgroundColor: color.value }" aria-hidden="true" />
                  <span class="visually-hidden">{{ color.label }}</span>
                </label>
              </div>
              <p v-if="projectErrors.color" class="settings-form__error">{{ projectErrors.color }}</p>
            </fieldset>
            <FormField
              id="settings-project-call-link"
              label="Call link"
              hint="The project’s Google Meet, Microsoft Teams, Zoom or Jitsi link. Team Chat, the board and Meetings offer “Join call” with it."
              :error="projectErrors.meetingUrl"
            >
              <template #default="{ describedBy, invalid }">
                <input
                  id="settings-project-call-link"
                  v-model="projectForm.meetingUrl"
                  class="form-control"
                  type="url"
                  inputmode="url"
                  autocomplete="off"
                  spellcheck="false"
                  placeholder="https://meet.google.com/abc-defg-hij"
                  :maxlength="MEETING_URL_MAX"
                  :aria-describedby="describedBy"
                  :aria-invalid="invalid"
                />
              </template>
            </FormField>
            <p class="settings-form__note">
              The key ({{ selectedProject.key }}) never changes: every task key is built from it.
              <RouterLink v-if="perms.canOpenModule('team')" :to="{ name: 'team', query: { section: 'projects' } }">
                Members and project roles are in Team &amp; roles.
              </RouterLink>
            </p>
            <div class="settings-form__actions">
              <button type="submit" class="btn btn--primary" :disabled="savingProject || !projectDirty">
                {{ savingProject ? 'Saving…' : 'Save project' }}
              </button>
            </div>
          </form>
        </BasePanel>

        <!-- ---------- Workspace (admins) ---------- -->
        <template v-else-if="section === 'workspace'">
          <BasePanel title="Workspace" subtitle="Settings for everyone in this workspace. Changes are in the audit log.">
            <div v-if="systemMessage" class="form-alert" role="alert">
              <AppIcon name="alert" :size="16" />
              <span>{{ systemMessage }}</span>
            </div>
            <form v-if="system" class="settings-form" novalidate @submit.prevent="saveSystem">
              <FormField
                id="settings-workspace-name"
                label="Workspace name"
                hint="Shown under DevFlow in the sidebar."
                :error="systemErrors.workspaceName"
                required
              >
                <template #default="{ describedBy, invalid }">
                  <input
                    id="settings-workspace-name"
                    v-model="systemForm.workspaceName"
                    class="form-control"
                    maxlength="60"
                    :aria-describedby="describedBy"
                    :aria-invalid="invalid"
                  />
                </template>
              </FormField>
              <FormField
                id="settings-session-timeout"
                label="Sign people out after"
                hint="Without any activity. Applies from each person’s next sign-in."
                :error="systemErrors.sessionTimeoutMinutes"
              >
                <template #default="{ describedBy, invalid }">
                  <select
                    id="settings-session-timeout"
                    v-model.number="systemForm.sessionTimeoutMinutes"
                    class="form-control"
                    :aria-describedby="describedBy"
                    :aria-invalid="invalid"
                  >
                    <option v-for="minutes in system.sessionTimeoutChoices" :key="minutes" :value="minutes">
                      {{ hoursLabel(minutes) }}
                    </option>
                  </select>
                </template>
              </FormField>
              <p class="settings-form__note">Last changed: {{ formatWhen(system.updatedAt) }}.</p>
              <div class="settings-form__actions">
                <button type="submit" class="btn btn--primary" :disabled="savingSystem || !systemDirty">
                  {{ savingSystem ? 'Saving…' : 'Save workspace' }}
                </button>
              </div>
            </form>
          </BasePanel>

          <BasePanel
            v-if="system"
            title="Security"
            subtitle="How the workspace is protected. These are set where the API runs (its environment), not here."
          >
            <dl class="facts">
              <div v-for="fact in securityFacts" :key="fact.label" class="facts__row">
                <dt>{{ fact.label }}</dt>
                <dd class="facts__fact">
                  <AppIcon :name="fact.ok ? 'check' : 'alert'" :size="14" :class="fact.ok ? 'facts__ok' : 'facts__warn'" />
                  <span>{{ fact.value }}</span>
                </dd>
              </div>
            </dl>
            <p class="settings-form__note">
              People, roles and their history are in <RouterLink :to="{ name: 'team' }">Team &amp; roles</RouterLink>.
            </p>
          </BasePanel>
        </template>

        <component :is="DemoPanel" v-if="DemoPanel && section === 'demo'" />
        <AppBuildInfo v-if="section === 'profile'" />
      </div>
    </div>

    <ChangePasswordDialog :open="passwordDialogOpen" @close="passwordDialogOpen = false" />
  </div>
</template>

<style scoped>
.settings-page__layout {
  display: grid;
  gap: var(--space-5);
  align-items: start;
}

@media (min-width: 900px) {
  .settings-page__layout {
    grid-template-columns: 220px minmax(0, 1fr);
  }
}

.settings-page__content {
  display: grid;
  gap: var(--space-5);
  min-width: 0;
}

/* Sections: tabs (wrapping onto a second line if needed) on narrow screens, a list beside the content on wide ones. */
.settings-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-1);
  border-bottom: 1px solid var(--color-border);
}

.settings-nav__link {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: -1px;
  padding: var(--space-2) var(--space-3);
  border-bottom: 2px solid transparent;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  text-decoration: none;
  white-space: nowrap;
}

.settings-nav__link:hover {
  color: var(--color-text);
}

.settings-nav__link[aria-current='page'] {
  border-bottom-color: var(--color-primary-600);
  color: var(--color-text);
}

@media (min-width: 900px) {
  .settings-nav {
    flex-direction: column;
    border-bottom: none;
  }

  .settings-nav__link {
    margin-bottom: 0;
    border-bottom: none;
    border-radius: var(--radius-md);
  }

  .settings-nav__link[aria-current='page'] {
    background: var(--color-bg-hover, var(--color-gray-100));
  }
}

.settings-form {
  display: grid;
  gap: var(--space-4);
  max-width: 560px;
}

.settings-form__field {
  display: grid;
  gap: var(--space-2);
}

.settings-form__note {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.settings-form__error {
  color: var(--color-danger-600, #b42318);
  font-size: var(--text-sm);
}

.settings-form__actions {
  display: flex;
  justify-content: flex-end;
}

.profile-preview {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
}

.profile-preview__name {
  font-weight: var(--weight-semibold);
}

.profile-preview__meta {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.color-field {
  margin: 0;
  padding: 0;
  border: none;
}

.color-field__options {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.color-field__option {
  position: relative;
  cursor: pointer;
}

.color-field__option input {
  position: absolute;
  opacity: 0;
}

.color-field__swatch {
  display: block;
  width: 32px;
  height: 32px;
  border: 2px solid transparent;
  border-radius: var(--radius-full);
  box-shadow: inset 0 0 0 2px var(--color-bg-surface);
}

.color-field__option input:checked + .color-field__swatch {
  border-color: var(--color-text);
}

.color-field__option input:focus-visible + .color-field__swatch {
  outline: 2px solid var(--color-primary-600);
  outline-offset: 2px;
}

.toggle-list {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.toggle-list__item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  cursor: pointer;
}

.toggle-list__item input {
  margin-top: 3px;
}

.toggle-list__label {
  display: block;
  font-weight: var(--weight-medium);
}

.toggle-list__hint {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.facts {
  display: grid;
  gap: var(--space-3);
  margin: 0;
}

.facts__row {
  display: grid;
  gap: var(--space-1);
}

@media (min-width: 640px) {
  .facts__row {
    grid-template-columns: 180px minmax(0, 1fr);
    gap: var(--space-4);
  }
}

.facts dt {
  font-weight: var(--weight-semibold);
}

.facts dd {
  margin: 0;
  color: var(--color-text-secondary);
}

.facts__fact {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.facts__fact > svg {
  flex: none;
  margin-top: 3px;
}

.facts__action {
  margin-top: var(--space-2);
  display: flex;
  width: fit-content;
}

.facts__ok {
  color: var(--color-success-600, #067647);
}

.facts__warn {
  color: var(--color-warning-600, #b54708);
}
</style>
