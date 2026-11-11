import { computed, toValue, watch } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { useLiveEvents } from './useLiveEvents.js'
import { createTestCase, fetchProjectQa, recordTestResult, updateTestCase } from '@/services/qaService.js'

/** Which list each live update goes into. */
const LIVE_LISTS = { 'testCase.saved': 'testCases', 'testResult.saved': 'results', 'task.saved': 'tasks' }

/**
 * One project's QA data (test cases, results, tasks) plus the actions that change it.
 *
 *   const qa = useProjectQa(() => project.value?.id)
 *   const qa = useProjectQa(() => project.value?.id, { local: useLocalQa() })  // Android app (Step 7)
 *
 * Actions throw when the save fails, so the caller can show the error.
 * A save that finishes after the user switched projects doesn't touch the new project's data.
 * What others save in this project (cases, results, bug tasks) arrives live.
 *
 * With `local`, the data comes from the phone offline, and results recorded offline are saved on
 * the phone only; going offline or back online loads the data again in the background.
 */
export function useProjectQa(projectSource, { local = null } = {}) {
  const { data, status, error, reload, refresh } = useAsyncData(projectSource, (projectId) =>
    local ? local.loadProjectQa(projectId) : fetchProjectQa(projectId),
  )
  if (local) watch(local.offline, () => refresh())

  const testCases = computed(() => data.value?.testCases ?? [])
  const results = computed(() => data.value?.results ?? [])
  const tasks = computed(() => data.value?.tasks ?? [])

  function update(projectId, changes) {
    if (projectId !== toValue(projectSource) || !data.value) return
    data.value = { ...data.value, ...changes }
  }

  /** Adds or replaces by id. An older version (updatedAt) never replaces a newer one. */
  function upsert(list, item) {
    const existing = list.find((other) => other.id === item.id)
    if (!existing) return [...list, item]
    if (existing.updatedAt && item.updatedAt && existing.updatedAt > item.updatedAt) return list
    return list.map((other) => (other.id === item.id ? item : other))
  }

  useLiveEvents((event) => {
    if (event.type === 'resync') {
      refresh()
      return
    }
    const listName = LIVE_LISTS[event.type]
    if (!listName || status.value !== 'success') return
    const lists = { testCases: testCases.value, results: results.value, tasks: tasks.value }
    update(event.projectId, { [listName]: upsert(lists[listName], event.data) })
  })

  async function addTestCase(projectId, input) {
    const created = await createTestCase(projectId, input)
    update(created.projectId, { testCases: upsert(testCases.value, created) })
    return created
  }

  async function editTestCase(testCaseId, changes) {
    const saved = await updateTestCase(testCaseId, changes)
    update(saved.projectId, { testCases: upsert(testCases.value, saved) })
    return saved
  }

  /** The case's newest result (server's or the phone's), or null. */
  function latestResultOf(testCaseId) {
    return results.value
      .filter((result) => result.testCaseId === testCaseId)
      .reduce((newest, result) => (!newest || result.executedAt > newest.executedAt ? result : newest), null)
  }

  /** Resolves with { result, bugTask } (see qaService.recordTestResult). */
  async function recordResult(testCaseId, input) {
    let saved
    if (local?.offline.value) {
      const testCase = testCases.value.find((item) => item.id === testCaseId)
      if (!testCase) throw new Error('This test case isn’t saved on this phone.')
      // The project's bugs, and the bug reports saved on the phone (Step 8 sends them first).
      const bugTaskIds = tasks.value.filter((task) => task.type === 'bug').map((task) => task.id)
      saved = await local.recordResult(testCase, input, { bugTaskIds })
    } else {
      if (local) await local.assertCanRecord(testCaseId, input, latestResultOf(testCaseId)?.bugTaskId ?? null)
      saved = await recordTestResult(testCaseId, input)
    }
    update(saved.result.projectId, {
      results: upsert(results.value, saved.result), // the live update may have added it already
      tasks: saved.bugTask ? upsert(tasks.value, saved.bugTask) : tasks.value,
    })
    return saved
  }

  return { testCases, results, tasks, status, error, reload, addTestCase, editTestCase, recordResult }
}
