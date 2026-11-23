import { afterEach, expect, it, vi } from 'vitest'
import { openResult } from '../openResult'

afterEach(() => window.history.replaceState(null, '', '/'))

it('opens the result without a page load: keeps the path, sets resultId and moves to #sim-result', () => {
  window.history.replaceState(null, '', '/#sim-place')
  const moved = vi.fn()
  window.addEventListener('hashchange', moved)
  try {
    openResult('res_01ABC')
  } finally {
    window.removeEventListener('hashchange', moved)
  }
  expect(window.location.pathname).toBe('/')
  expect(new URLSearchParams(window.location.search).get('resultId')).toBe('res_01ABC')
  expect(window.location.hash).toBe('#sim-result')
  expect(moved).toHaveBeenCalledOnce()
})

it('replaces an older resultId instead of adding a second one', () => {
  window.history.replaceState(null, '', '/?resultId=res_old#sim-result')
  openResult('res_new')
  expect(new URLSearchParams(window.location.search).getAll('resultId')).toEqual(['res_new'])
})
