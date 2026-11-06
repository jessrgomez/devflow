<script setup>
/*
 * A project's members, their project roles and permission restrictions. Everyone can see them;
 * managers, admins and the project's Project Manager or Team Lead can change them (`canManage`).
 * The API enforces the same rules and a few more, which the form shows up front:
 *   - nobody changes their own project role or restrictions
 *   - only managers and admins add, change or remove a Project Manager, and restrict a Project
 *     Manager, a manager or an admin
 * `submit(members)` saves [{ userId, projectRole, restrictions }] and throws on failure.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import MemberPermissions from '@/components/projects/MemberPermissions.vue'
import { PROJECT_ROLES, getProjectRoleMeta, getRoleMeta } from '@/constants/roles.js'
import { DEFAULT_GRANTS, projectPermissionsFor } from '@/utils/permissions.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  project: { type: Object, default: null },
  usersById: { type: Object, default: () => ({}) },
  /** People who can be added (active accounts; deactivated members already here stay). */
  people: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  /** May this person change members and roles? */
  canManage: { type: Boolean, default: false },
  /** Managers and admins: may also add, change or remove the Project Manager, and restrict the protected. */
  canManageProjectManager: { type: Boolean, default: false },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const workspace = useWorkspaceStore()

const PROJECT_MANAGER = 'project_manager'

const rows = ref([])
const original = ref({})
const personToAdd = ref('')
/** userId -> is their permissions panel open? */
const expanded = ref({})
const saving = ref(false)
const error = ref('')
const initialSnapshot = ref('')

watch(
  () => props.open,
  (open) => {
    if (!open || !props.project) return
    const roles = props.project.memberRoles ?? {}
    const restrictions = props.project.memberRestrictions ?? {}
    rows.value = props.project.memberIds.map((userId) => ({
      userId,
      projectRole: roles[userId] ?? '',
      restrictions: [...(restrictions[userId] ?? [])],
    }))
    expanded.value = {}
    original.value = Object.fromEntries(rows.value.map((row) => [row.userId, row.projectRole]))
    personToAdd.value = ''
    error.value = ''
    initialSnapshot.value = JSON.stringify(rows.value)
  },
  { immediate: true },
)

const isDirty = computed(() => JSON.stringify(rows.value) !== initialSnapshot.value)
const addablePeople = computed(() =>
  props.people.filter((person) => !rows.value.some((row) => row.userId === person.id)),
)

/** Why this row's role can't be changed, or ''. */
function roleLock(row) {
  if (row.userId === props.currentUserId) return 'You can’t change your own project role.'
  if (!props.canManageProjectManager && original.value[row.userId] === PROJECT_MANAGER) {
    return 'Only managers and admins can change the Project Manager.'
  }
  return ''
}

/**
 * What this row's roles give in the project with the configured role permissions, before
 * restrictions (a preview; the API decides).
 */
function grantedFor(row) {
  return projectPermissionsFor(
    {
      workspaceRole: props.usersById[row.userId]?.role ?? 'member',
      isMember: true,
      projectRole: row.projectRole || null,
    },
    workspace.roleGrants ?? DEFAULT_GRANTS,
  ).filter((key) => key !== 'projects.view')
}

/** The restrictions that take something away now (ones the roles don't give change nothing). */
function activeRestrictions(row) {
  const granted = grantedFor(row)
  return row.restrictions.filter((key) => granted.includes(key))
}

/** Why this row's restrictions can't be changed, or ''. */
function restrictionLock(row) {
  if (row.userId === props.currentUserId) return 'You can’t change your own restrictions.'
  const workspaceRole = props.usersById[row.userId]?.role
  // As the API decides: a role with "Oversee Project Managers" (projects.manage) in the matrix.
  const oversees = (workspace.roleGrants ?? DEFAULT_GRANTS).workspace?.[workspaceRole]?.includes('projects.manage')
  const isProtected =
    original.value[row.userId] === PROJECT_MANAGER || row.projectRole === PROJECT_MANAGER || Boolean(oversees)
  if (!props.canManageProjectManager && isProtected) {
    return 'Only managers and admins can restrict a Project Manager, a manager or an admin.'
  }
  return ''
}

function permissionsSummary(row) {
  const off = activeRestrictions(row).length
  return off === 0 ? 'All permissions' : `${off} turned off`
}

function toggleExpanded(userId) {
  expanded.value = { ...expanded.value, [userId]: !expanded.value[userId] }
}

/** Why this row can't be removed, or ''. */
function removeLock(row) {
  if (!props.canManageProjectManager && original.value[row.userId] === PROJECT_MANAGER) {
    return 'Only managers and admins can remove the Project Manager.'
  }
  return ''
}

const roleOptions = computed(() =>
  PROJECT_ROLES.map((role) => ({
    ...role,
    disabled: role.key === PROJECT_MANAGER && !props.canManageProjectManager,
  })),
)

function describePerson(userId) {
  const user = props.usersById[userId]
  if (!user) return { name: 'Unknown person', note: '' }
  const notes = []
  if (user.title) notes.push(user.title)
  if (user.removed) notes.push('removed account')
  else if (!user.active) notes.push('deactivated')
  return { name: user.name, note: notes.join(' · '), user }
}

function addPerson() {
  if (!personToAdd.value) return
  rows.value = [...rows.value, { userId: personToAdd.value, projectRole: '', restrictions: [] }]
  personToAdd.value = ''
}

function removeRow(userId) {
  rows.value = rows.value.filter((row) => row.userId !== userId)
}

async function save() {
  error.value = ''
  if (rows.value.length === 0) {
    error.value = 'Add at least one team member.'
    return
  }
  saving.value = true
  try {
    await props.submit(
      rows.value.map((row) => ({
        userId: row.userId,
        projectRole: row.projectRole || null,
        restrictions: row.restrictions,
      })),
    )
    initialSnapshot.value = JSON.stringify(rows.value)
    emit('close')
  } catch (err) {
    error.value = err?.message || 'The members couldn’t be saved. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirmDiscard = useDiscardConfirm()

async function confirmClose() {
  if (saving.value) return false
  return !isDirty.value || (await confirmDiscard('Discard your changes to the members?'))
}

async function cancel() {
  if (await confirmClose()) emit('close')
}
</script>

<template>
  <BaseDialog
    :open="open"
    :title="project ? `Members & roles · ${project.name}` : 'Members & roles'"
    size="lg"
    :before-close="confirmClose"
    @close="emit('close')"
  >
    <p class="members__intro">
      A project role says what someone does in this project; it can differ from project to project.
      It never goes beyond their workspace role: viewers stay read-only. Under Permissions you can turn
      off something a member’s roles allow, in this project only.
      <template v-if="!canManage">
        Only managers, admins and the project’s Project Manager or Team Lead can change members and roles.
      </template>
    </p>

    <div v-if="error" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ error }}</span>
    </div>

    <ul role="list" class="members" :aria-busy="saving">
      <li v-for="row in rows" :key="row.userId" class="member">
        <BaseAvatar :user="describePerson(row.userId).user ?? null" :size="32" decorative />
        <div class="member__who">
          <span class="member__name">
            {{ describePerson(row.userId).name }}
            <span v-if="row.userId === currentUserId" class="member__you">(you)</span>
          </span>
          <span class="member__note">
            {{ describePerson(row.userId).note }}
            <BaseBadge
              v-if="usersById[row.userId] && usersById[row.userId].role !== 'member'"
              :tone="getRoleMeta(usersById[row.userId].role).tone"
            >
              {{ getRoleMeta(usersById[row.userId].role).label }}
            </BaseBadge>
          </span>
        </div>

        <template v-if="canManage">
          <div class="member__role">
            <label :for="`member-role-${row.userId}`" class="visually-hidden">
              Project role of {{ describePerson(row.userId).name }}
            </label>
            <select
              :id="`member-role-${row.userId}`"
              v-model="row.projectRole"
              class="form-control"
              :disabled="saving || Boolean(roleLock(row))"
              :title="roleLock(row) || undefined"
              :aria-describedby="roleLock(row) ? `member-lock-${row.userId}` : undefined"
            >
              <option value="">No project role</option>
              <option v-for="role in roleOptions" :key="role.key" :value="role.key" :disabled="role.disabled">
                {{ role.label }}
              </option>
            </select>
            <span v-if="roleLock(row)" :id="`member-lock-${row.userId}`" class="member__lock">{{ roleLock(row) }}</span>
            <button
              type="button"
              class="member__permissions-toggle"
              :aria-expanded="Boolean(expanded[row.userId])"
              :aria-controls="`member-permissions-${row.userId}`"
              @click="toggleExpanded(row.userId)"
            >
              <AppIcon :name="activeRestrictions(row).length ? 'lock' : 'shield'" :size="14" />
              <span>Permissions: {{ permissionsSummary(row) }}</span>
              <span class="visually-hidden"> for {{ describePerson(row.userId).name }}</span>
            </button>
          </div>
          <button
            type="button"
            class="icon-btn"
            :aria-label="`Remove ${describePerson(row.userId).name} from the project`"
            :title="removeLock(row) || 'Remove from the project'"
            :disabled="saving || Boolean(removeLock(row))"
            @click="removeRow(row.userId)"
          >
            <AppIcon name="close" :size="16" />
          </button>
        </template>
        <span v-else class="member__role-text">
          {{ getProjectRoleMeta(row.projectRole)?.label ?? 'No project role' }}
          <template v-if="activeRestrictions(row).length"> · {{ permissionsSummary(row) }}</template>
        </span>

        <div
          v-if="canManage && expanded[row.userId]"
          :id="`member-permissions-${row.userId}`"
          class="member__permissions"
        >
          <MemberPermissions
            v-model="row.restrictions"
            :granted="grantedFor(row)"
            :person-name="describePerson(row.userId).name"
            :id-prefix="`member-permissions-${row.userId}`"
            :lock-reason="restrictionLock(row)"
            :disabled="saving"
          />
        </div>
      </li>
    </ul>

    <div v-if="canManage" class="members__add">
      <label for="member-add" class="field-legend">Add someone</label>
      <div class="members__add-row">
        <select id="member-add" v-model="personToAdd" class="form-control" :disabled="saving || !addablePeople.length">
          <option value="">{{ addablePeople.length ? 'Choose a person' : 'Everyone is on this project' }}</option>
          <option v-for="person in addablePeople" :key="person.id" :value="person.id">
            {{ person.name }}{{ person.title ? ` · ${person.title}` : '' }}
          </option>
        </select>
        <button type="button" class="btn btn--secondary" :disabled="saving || !personToAdd" @click="addPerson">
          <AppIcon name="plus" :size="16" />
          Add
        </button>
      </div>
      <p class="members__hint">New members join without a project role. Changes are recorded in the audit log.</p>
    </div>

    <template #footer>
      <template v-if="canManage">
        <button type="button" class="btn btn--secondary" :disabled="saving" @click="cancel">Cancel</button>
        <button type="button" class="btn btn--primary" :disabled="saving || !isDirty" @click="save">
          {{ saving ? 'Saving…' : 'Save members' }}
        </button>
      </template>
      <button v-else type="button" class="btn btn--secondary" @click="emit('close')">Close</button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.members__intro {
  margin-bottom: var(--space-4);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.members {
  display: grid;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.member {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.member:last-child {
  border-bottom: none;
}

.member__who {
  display: grid;
  min-width: 0;
}

.member__name {
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.member__you {
  color: var(--color-text-muted);
  font-weight: var(--weight-regular, 400);
}

.member__note {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

/* Narrow: the role picker goes under the name, the remove button stays on the right. */
.member__role {
  display: grid;
  grid-column: 2 / 3;
  gap: 2px;
}

.member > .icon-btn {
  grid-row: 1;
  grid-column: 3;
}

.member__role-text {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.member__lock {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.member__permissions-toggle {
  display: inline-flex;
  align-items: center;
  justify-self: start;
  gap: var(--space-1);
  margin-top: 2px;
  padding: 2px 0;
  border: none;
  background: none;
  color: var(--color-text-link, var(--color-primary));
  font: inherit;
  font-size: var(--text-xs);
  cursor: pointer;
}

.member__permissions-toggle:hover {
  text-decoration: underline;
}

.member__permissions {
  grid-column: 1 / -1;
  min-width: 0;
}

.members__add {
  display: grid;
  gap: var(--space-2);
  margin-top: var(--space-4);
}

.members__add-row {
  display: flex;
  gap: var(--space-2);
}

.members__add-row .form-control {
  flex: 1;
  min-width: 0;
}

.members__hint {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

@media (min-width: 640px) {
  .member {
    grid-template-columns: auto minmax(0, 1fr) minmax(190px, 220px) auto;
  }

  .member__role {
    grid-column: auto;
  }

  .member > .icon-btn {
    grid-row: auto;
    grid-column: auto;
  }
}
</style>
