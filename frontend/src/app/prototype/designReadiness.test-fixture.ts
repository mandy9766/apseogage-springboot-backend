import { vi } from 'vitest'

/** Design-only interaction suites predate the live Twin boundary. Keep their editor,
 * keyboard, undo and draft-navigation coverage without fabricating financial data.
 * This module is never imported by production or the unmocked Twin HTTP/route suite.
 */
vi.mock('@/features/twin/useTwin', async (importOriginal) => {
  const original = await importOriginal<typeof import('@/features/twin/useTwin')>()
  return {
    ...original,
    useTwin: () => ({
      simulationReady: true,
      data: undefined,
      error: null,
      loading: false,
      scope: undefined,
    }),
  }
})

// Design navigation keeps explicit sample history; real history transport is tested separately.
vi.mock('@/features/simulation-history', async (importOriginal) => {
  const original = await importOriginal<typeof import('@/features/simulation-history')>()
  return {
    ...original,
    PrototypeHistory: (props: Parameters<typeof original.PrototypeHistory>[0]) =>
      original.PrototypeHistory({ ...props, live: false }),
  }
})
