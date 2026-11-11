import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useToastStore } from './toastStore.js'

beforeEach(() => {
  setActivePinia(createPinia())
  vi.useFakeTimers()
})
afterEach(() => vi.useRealTimers())

describe('toasts', () => {
  it('shows the same message once, for its full time again, instead of stacking it', () => {
    const toast = useToastStore()
    const message = 'DevFlow still can’t reach the server, so you’re still offline.'
    const first = toast.info(message)
    vi.advanceTimersByTime(4000)
    for (let i = 0; i < 5; i++) expect(toast.info(message)).toBe(first)
    expect(toast.toasts).toHaveLength(1)
    vi.advanceTimersByTime(4000) // 8 s after the first, 4 s after the last: still up
    expect(toast.toasts).toHaveLength(1)
    vi.advanceTimersByTime(1000)
    expect(toast.toasts).toHaveLength(0)
  })

  it('still stacks different messages, and the same text in another tone', () => {
    const toast = useToastStore()
    toast.info('Saved.')
    toast.success('Saved.')
    toast.info('Moved.')
    expect(toast.toasts.map((t) => `${t.tone}:${t.message}`)).toEqual(['info:Saved.', 'success:Saved.', 'info:Moved.'])
  })

  it('a dismissed message can show again', () => {
    const toast = useToastStore()
    const id = toast.error('Couldn’t save.')
    toast.dismiss(id)
    expect(toast.error('Couldn’t save.')).not.toBe(id)
    expect(toast.toasts).toHaveLength(1)
  })
})
