import { computed, toValue } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { useLiveEvents } from './useLiveEvents.js'
import { useLocalTasks } from './useLocalTasks.js'
import { createRelease, fetchProjectReleases, recordDeployment, updateRelease } from '@/services/releaseService.js'
import { updateTask } from '@/services/taskService.js'

/** Which list each live update goes into. */
const LIVE_LISTS = {
  'release.saved': 'releases',
  'deployment.created': 'deployments',
  'git.linked': 'gitLinks',
  'task.saved': 'tasks',
  'testCase.saved': 'testCases',
  'testResult.saved': 'results',
}

/**
 * One project's releases plus what the Releases page needs around them
 * (deployments, Git links, tasks, test cases and results), kept current by
 * live updates, and the actions that change them.
 *
 *   const releases = useProjectReleases(() => project.value?.id)
 *
 * Actions throw when the save fails, so the caller can show the error.
 */
export function useProjectReleases(projectSource) {
  const local = useLocalTasks()
  const { data, status, error, reload, refresh } = useAsyncData(projectSource, (projectId) =>
    fetchProjectReleases(projectId),
  )
  const list = (name) => computed(() => data.value?.[name] ?? [])
  const lists = {
    releases: list('releases'),
    deployments: list('deployments'),
    gitLinks: list('gitLinks'),
    tasks: list('tasks'),
    testCases: list('testCases'),
    results: list('results'),
  }

  /** Adds or replaces by id in one list, for the project on screen. An older version never wins. */
  function put(listName, item) {
    if (!data.value || item.projectId !== toValue(projectSource)) return
    const current = data.value[listName]
    const existing = current.find((other) => other.id === item.id)
    if (existing?.updatedAt && item.updatedAt && existing.updatedAt > item.updatedAt) return
    data.value = {
      ...data.value,
      [listName]: existing ? current.map((other) => (other.id === item.id ? item : other)) : [...current, item],
    }
  }

  useLiveEvents((event) => {
    if (event.type === 'resync') refresh()
    else if (LIVE_LISTS[event.type] && status.value === 'success') put(LIVE_LISTS[event.type], event.data)
  })

  async function addRelease(projectId, input) {
    const created = await createRelease(projectId, input)
    put('releases', created)
    return created
  }

  async function editRelease(releaseId, changes) {
    const saved = await updateRelease(releaseId, changes)
    put('releases', saved)
    return saved
  }

  /** Resolves with the deployment; a production one may also ship the release (it arrives live). */
  async function addDeployment(releaseId, input) {
    const saved = await recordDeployment(releaseId, input)
    put('deployments', saved)
    return saved
  }

  /**
   * Plans a task into a release, or takes it out (releaseId null). Android app: not a task with
   * changes saved on the phone and not sent yet (useLocalTasks).
   */
  async function setTaskRelease(taskId, releaseId) {
    await local.assertEditable(taskId)
    const saved = await updateTask(taskId, { releaseId })
    put('tasks', saved)
    return saved
  }

  return { ...lists, status, error, reload, addRelease, editRelease, addDeployment, setTaskRelease }
}
