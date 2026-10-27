import { onBeforeUnmount, ref } from 'vue'

/*
 * Layout breakpoints used from JavaScript. CSS media queries can't read
 * custom properties, so the same values appear in component styles:
 * keep them in sync when changing either side.
 *   < 768px      mobile: sidebar is an off-canvas drawer
 *   768–1023px   tablet: sidebar collapses to an icon rail
 *   >= 1024px    desktop: full sidebar
 */
export const MEDIA_QUERIES = {
  tabletUp: '(min-width: 768px)',
  railOnly: '(min-width: 768px) and (max-width: 1023.98px)',
}

/** Reactive `matches` for a CSS media query. */
export function useMediaQuery(query) {
  const mediaQueryList = window.matchMedia(query)
  const matches = ref(mediaQueryList.matches)

  const update = (event) => {
    matches.value = event.matches
  }

  mediaQueryList.addEventListener('change', update)
  onBeforeUnmount(() => mediaQueryList.removeEventListener('change', update))

  return matches
}
