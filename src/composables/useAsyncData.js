import { getCurrentScope, onScopeDispose, ref, shallowRef, toValue, watch } from 'vue'

/** A burst of live updates (e.g. a test result that also moves its bug) causes one refresh. */
const REFRESH_DELAY_MS = 300

/**
 * Loads data whenever `source` changes and tracks the request state.
 *
 *   const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
 *     () => store.currentProjectId,
 *     (projectId) => fetchProjectDashboard(projectId),
 *   )
 *
 * status: 'idle' (source is empty) | 'loading' | 'success' | 'error'
 * reload()       loads again, showing the loading state (e.g. "Try again")
 * refresh()      reloads in the background: the data on screen stays until the new data
 *                arrives, and if that fails the old data stays (used for live updates)
 * refreshSoon()  refresh() after a short pause, once for several calls in a row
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
  let refreshTimer = null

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

  async function refresh() {
    clearTimeout(refreshTimer)
    const key = toValue(source)
    // Nothing on screen to keep (still loading, or the last load failed): a normal load.
    if (status.value !== 'success' || key === null || key === undefined) return load()

    const requestId = ++latestRequestId
    try {
      const result = await fetcher(key)
      if (requestId === latestRequestId) data.value = result
    } catch {
      // Keep showing the data we have; the next update or reload tries again.
    }
  }

  function refreshSoon() {
    clearTimeout(refreshTimer)
    refreshTimer = setTimeout(refresh, REFRESH_DELAY_MS)
  }

  watch(() => toValue(source), load, { immediate: true })
  if (getCurrentScope()) onScopeDispose(() => clearTimeout(refreshTimer))

  return { data, status, error, reload: load, refresh, refreshSoon }
}
