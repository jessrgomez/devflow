import { getCurrentScope, onScopeDispose } from 'vue'
import { useLiveStore } from '@/stores/liveStore.js'

/**
 * Calls `handler(event)` for every live update while the calling component
 * (or effect scope) exists.
 *
 *   useLiveEvents((event) => {
 *     if (event.type === 'task.saved') putTask(event.data)
 *     if (event.type === 'resync') refresh()
 *   })
 *
 * Events are { type, projectId?, data? } (see services/liveService.js), plus
 * { type: 'resync' } after a reconnect, when anything may have been missed.
 */
export function useLiveEvents(handler) {
  const unsubscribe = useLiveStore().subscribe(handler)
  if (getCurrentScope()) onScopeDispose(unsubscribe)
  return unsubscribe
}
