/*
 * The Android app (Capacitor) only; in a browser, setUpNativeApp does nothing. The app shows the
 * same pages as the web app, built into it (capacitor.config.js), so this only adds what a phone
 * needs on top. Signing in with tokens: deviceSession.js.
 *
 * Hardware back button, in this order:
 *   1. an open dialog closes, as with Escape (a form with unsaved changes asks first);
 *   2. an open list or menu (chat @mentions, user, notifications, project, search results), the
 *      navigation drawer or the search panel closes, as with Escape;
 *   3. otherwise the app goes back to the previous page;
 *   4. on the first page, the app moves to the background instead of closing.
 *
 * Local database (src/offline/): opened, and its schema brought up to date, at start-up, in the
 * background. Only the cleanup on signing in and out uses it yet (offlineSession.js); if it fails, the
 * app works as before (online).
 *
 * Offline access (signing in without the server): offlineAccess.js, offlineSession.js, authStore.
 *
 * Files (evidence, bug attachments): the app can't open or save them yet. A file opened in the app's
 * only window would replace DevFlow and leave no way back, so their links show a message instead.
 */
import { useToastStore } from '@/stores/toastStore.js'
import { apiBaseUrl, isAndroidShell, isNativeApp } from './platform.js'

export const FILES_UNAVAILABLE_MESSAGE =
  'Files can’t be opened in the Android app yet. To view this one, open DevFlow in a browser.'

export async function setUpNativeApp(router) {
  // The DevFlow Demo APK gets the back button and the file-link message, not the phone database.
  if (!isAndroidShell()) return

  const toast = useToastStore()
  document.addEventListener(
    'click',
    (event) => {
      if (isApiLink(event.target, window.location, apiBaseUrl())) {
        event.preventDefault()
        toast.info(FILES_UNAVAILABLE_MESSAGE)
      }
    },
    true,
  )

  if (isNativeApp()) {
    import('@/offline/localDatabase.js')
      .then(({ localDatabase }) => localDatabase.init())
      .catch((error) => console.warn('Local database unavailable:', error?.code ?? '', error?.message ?? error))
  }

  // Loaded only in the app (a separate chunk the browser never downloads).
  const { App } = await import('@capacitor/app')
  // Back to the app: changes saved on the phone are sent if it's online (stores/syncStore.js).
  App.addListener('resume', () => window.dispatchEvent(new Event('devflow:resume')))
  App.addListener('backButton', () => {
    if (closeTopmostOverlay(document)) return
    if (window.history.state?.back) {
      router.back()
      return
    }
    App.minimizeApp()
  })
}

/**
 * A link to the API (a file download), not to a page of the app: on the page's own origin, or on the
 * API's address when the app's pages are built into it (`apiBase`).
 */
export function isApiLink(target, location, apiBase = '') {
  const link = target?.closest?.('a[href]')
  if (!link) return false
  const url = new URL(link.getAttribute('href'), location.href)
  const apiOrigin = apiBase ? new URL(apiBase).origin : location.origin
  return (url.origin === location.origin || url.origin === apiOrigin) && url.pathname.startsWith('/api/')
}

/** Closes the dialog, list, menu, drawer or search panel on top, the way Escape does; false when none is open. */
export function closeTopmostOverlay(doc) {
  const dialogs = [...doc.querySelectorAll('dialog[open]')]
  if (dialogs.length) {
    // The dialog on top holds the focus (the ones under it are inert); otherwise the last one opened. A
    // dialog opened from inside another is inside it too: the innermost one holding the focus is on top.
    const top = dialogs.filter((dialog) => dialog.contains(doc.activeElement)).pop() ?? dialogs[dialogs.length - 1]
    // BaseDialog answers "cancel" like Escape: it asks before discarding unsaved changes.
    top.dispatchEvent(new Event('cancel', { cancelable: true }))
    return true
  }

  // The @mention suggestions in Team Chat close on Escape in the message box.
  const mentionBox = doc.querySelector('.composer .mentions')?.closest('.composer')?.querySelector('textarea')
  if (mentionBox) {
    pressEscape(mentionBox)
    return true
  }

  // Menus (user, notifications, project), the navigation drawer's button and the search results
  // mark their trigger aria-expanded; they all close on Escape.
  const expanded = doc.querySelector('[aria-expanded="true"]')
  if (expanded) {
    pressEscape(expanded)
    return true
  }

  // The search panel that covers the top bar on phones: its Cancel button closes it.
  const searchCancel = doc.querySelector('.global-search.is-panel .global-search__cancel')
  if (searchCancel) {
    searchCancel.click()
    return true
  }
  return false
}

function pressEscape(element) {
  element.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
}
