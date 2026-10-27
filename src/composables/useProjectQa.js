import { computed, toValue } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { createTestCase, fetchProjectQa, recordTestResult, updateTestCase } from '@/services/qaService.js'

/**
 * One project's QA data (test cases, results, tasks) plus the actions that change it.
 *
 *   const qa = useProjectQa(() => project.value?.id)
 *
 * Actions throw when the save fails, so the caller can show the error.
 * A save that finishes after the user switched projects doesn't touch the new project's data.
 */
export function useProjectQa(projectSource) {
  const { data, status, error, reload } = useAsyncData(projectSource, (projectId) => fetchProjectQa(projectId))

  const testCases = computed(() => data.value?.testCases ?? [])
  const results = computed(() => data.value?.results ?? [])
  const tasks = computed(() => data.value?.tasks ?? [])

  function update(projectId, changes) {
    if (projectId !== toValue(projectSource) || !data.value) return
    data.value = { ...data.value, ...changes }
  }

  function upsert(list, item) {
    return list.some((existing) => existing.id === item.id)
      ? list.map((existing) => (existing.id === item.id ? item : existing))
      : [...list, item]
  }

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
      results: [...results.value, saved.result],
      tasks: saved.bugTask ? upsert(tasks.value, saved.bugTask) : tasks.value,
    })
    return saved
  }

  return { testCases, results, tasks, status, error, reload, addTestCase, editTestCase, recordResult }
}
