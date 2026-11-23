import { act, renderHook, waitFor, cleanup } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { useRecommendations } from '../useRecommendations'
import { recommendationApi } from '../recommendationApi'
const scope = { userId: 'u', businessId: 'biz_1', storeId: 'str_1' }
const draft = {
  scenarioId: 'scn_1',
  scenarioVersion: 1,
  twinVersion: 3,
  operatingPolicy: {
    profileType: 'KEEP_RESERVE',
    reserveRatio: 0.3,
    basis: 'BASELINE_REVENUE',
    targetMetric: 'MONTH_END_CASH_BALANCE',
    policyVersion: 'V6_20260908',
  },
} as never
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.useRealTimers()
})
it('reads a reused asynchronous Job then the OPTIMIZATION result', async () => {
  vi.spyOn(recommendationApi, 'start').mockResolvedValue({ jobId: 'job_1' })
  vi.spyOn(recommendationApi, 'job').mockResolvedValue({
    jobId: 'job_1',
    type: 'OPTIMIZATION',
    status: 'SUCCEEDED',
    scenarioVersion: 1,
    twinVersion: 3,
    resultRef: { type: 'OPTIMIZATION', id: 'opt_1' },
  })
  const result = vi
    .spyOn(recommendationApi, 'result')
    .mockResolvedValue({
      optimizationId: 'opt_1',
      scenarioId: 'scn_1',
      scenarioVersion: 1,
      twinVersion: 3,
      resultState: 'INFEASIBLE',
      feasible: false,
      plans: [],
    })
  const hook = renderHook(() => useRecommendations(scope, draft, 'k'))
  await act(() => hook.result.current.request('KEEP_RESERVE'))
  expect(result).toHaveBeenCalledWith(scope, draft, 'opt_1', expect.any(AbortSignal))
  expect(hook.result.current.result?.feasible).toBe(false)
  expect(hook.result.current.busy).toBe(false)
})
it('ignores a late result after scope/version changes', async () => {
  let resolve!: (v: { optimizationId: string }) => void
  const start = vi
    .spyOn(recommendationApi, 'start')
    .mockImplementation(() => new Promise((r) => (resolve = r)))
  const read = vi.spyOn(recommendationApi, 'result')
  const hook = renderHook(({ store }) => useRecommendations({ ...scope, storeId: store }, draft, 'k'), {
    initialProps: { store: 'str_1' },
  })
  let pending!: Promise<void>
  act(() => {
    pending = hook.result.current.request('MAX_REVENUE')
  })
  await waitFor(() => expect(start).toHaveBeenCalled())
  hook.rerender({ store: 'str_2' })
  await act(async () => {
    resolve({ optimizationId: 'opt_old' })
    await pending
  })
  expect(read).not.toHaveBeenCalled()
  expect(hook.result.current.result).toBeUndefined()
  expect(hook.result.current.busy).toBe(false)
})
it('retains the idempotency key after an uncertain admission failure', async () => {
  const start = vi.spyOn(recommendationApi, 'start').mockRejectedValue(Error('offline'))
  const hook = renderHook(() => useRecommendations(scope, draft, 'k'))
  await act(() => hook.result.current.request('KEEP_RESERVE'))
  await act(() => hook.result.current.request('KEEP_RESERVE'))
  expect(start.mock.calls[0]![3]).toBe(start.mock.calls[1]![3])
})
it('keeps the result across a draft version bump for the same search key, but starts a new Job', async () => {
  const start = vi.spyOn(recommendationApi, 'start').mockResolvedValue({ optimizationId: 'opt_1' })
  vi.spyOn(recommendationApi, 'result').mockResolvedValue({
    optimizationId: 'opt_1',
    scenarioId: 'scn_1',
    scenarioVersion: 1,
    twinVersion: 3,
    resultState: 'OPTIMAL',
    feasible: true,
    plans: [],
  })
  const basis = { span: { a: [0, 0] as [number, number] }, locks: { a: true } }
  const hook = renderHook(({ version }) =>
    useRecommendations(scope, { ...(draft as object), scenarioVersion: version } as never, 'k'), {
    initialProps: { version: 1 },
  })
  await act(() => hook.result.current.request('KEEP_RESERVE', basis))
  hook.rerender({ version: 2 })
  expect(hook.result.current.result?.optimizationId).toBe('opt_1')
  expect(hook.result.current.basis).toEqual(basis)
  await act(() => hook.result.current.request('KEEP_RESERVE', basis))
  expect(start.mock.calls[0]![3]).not.toBe(start.mock.calls[1]![3])
})
