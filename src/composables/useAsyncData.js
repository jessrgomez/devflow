import { ref, shallowRef, toValue, watch } from 'vue'

/**
 * Loads data whenever `source` changes and tracks the request state.
 *
 *   const { data, status, error, reload } = useAsyncData(
 *     () => store.currentProjectId,
 *     (projectId) => fetchProjectDashboard(projectId),
 *   )
 *
 * status: 'idle' (source is empty) | 'loading' | 'success' | 'error'
 *
 * If the source changes while a request is still running (for example the
 * user switches projects quickly), the older response is ignored so it
 * can't overwrite newer data.
 */
export function useAsyncData(source, fetcher) {
  const data = shallowRef(null)
  const status = ref('idle')
  const error = ref(null)
  let latestRequestId = 0

  async function load() {
    const key = toValue(source)
    const requestId = ++latestRequestId

    if (key === null || key === undefined) {
      status.value = 'idle'
      return
    }

    status.value = 'loading'
    error.value = null

    try {
      const result = await fetcher(key)
      if (requestId !== latestRequestId) return
      data.value = result
      status.value = 'success'
    } catch (err) {
      if (requestId !== latestRequestId) return
      error.value = err
      status.value = 'error'
    }
  }

  watch(() => toValue(source), load, { immediate: true })

  return { data, status, error, reload: load }
}
