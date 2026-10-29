import { computed, toValue } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { useLiveEvents } from './useLiveEvents.js'
import { createTestCase, fetchProjectQa, recordTestResult, updateTestCase } from '@/services/qaService.js'

/** Which list each live update goes into. */
const LIVE_LISTS = { 'testCase.saved': 'testCases', 'testResult.saved': 'results', 'task.saved': 'tasks' }

/**
 * One project's QA data (test cases, results, tasks) plus the actions that change it.
 *
 *   const qa = useProjectQa(() => project.value?.id)
 *
 * Actions throw when the save fails, so the caller can show the error.
 * A save that finishes after the user switched projects doesn't touch the new project's data.
 * What others save in this project (cases, results, bug tasks) arrives live.
 */
export function useProjectQa(projectSource) {
  const { data, status, error, reload, refresh } = useAsyncData(projectSource, (projectId) =>
    fetchProjectQa(projectId),
  )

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

  /** Resolves with { result, bugTask } (see qaService.recordTestResult). */
  async function recordResult(testCaseId, input) {
    const saved = await recordTestResult(testCaseId, input)
    update(saved.result.projectId, {
      results: upsert(results.value, saved.result), // the live update may have added it already
      tasks: saved.bugTask ? upsert(tasks.value, saved.bugTask) : tasks.value,
    })
    return saved
  }

  return { testCases, results, tasks, status, error, reload, addTestCase, editTestCase, recordResult }
}
