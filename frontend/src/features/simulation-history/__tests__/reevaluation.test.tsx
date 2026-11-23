import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { HistoryScreen } from '../HistoryScreen'
import { demoHistory } from '../sample'
import { demoComparison } from '../../result-comparison/sample'
import type { JobSnapshot } from '../../job-status'
import type { SavedReevaluationBinding } from '../SavedPlanReevaluation'

beforeEach(() => sessionStorage.clear())
afterEach(cleanup)
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((yes) => {
    resolve = yes
  })
  return { promise, resolve }
}
function fixture() {
  const history = { ...structuredClone(demoHistory), isSample: false }
  history.plans = [history.plans[1]!]
  const plan = history.plans[0]!
  const result = {
    ...structuredClone(demoComparison),
    businessId: history.businessId,
    storeId: history.storeId,
    isSample: false,
    runType: 'REEVALUATED' as const,
    scenarioVersion: plan.scenarioVersion,
  }
  result.plan.id = 'latest-result'
  result.plan.basis.twinVersion = 'twin-18'
  result.baseline.basis.twinVersion = 'twin-18'
  const updated = structuredClone(history)
  updated.plans[0]!.stale = false
  updated.plans[0]!.latest = {
    resultId: result.plan.id,
    evaluatedAt: result.asOf,
    scenarioVersion: result.scenarioVersion,
    baseMonth: result.plan.basis.baseMonth,
    riskResolution: result.plan.summary.riskResolution,
    minimumBalance: result.plan.summary.minimumBalance,
    minimumBalanceAt: result.plan.summary.minimumBalanceAt,
    endingBalance: result.plan.monthly[11]!.endingBalance,
  }
  const scope = {
    userId: 'user-1',
    businessId: history.businessId,
    storeId: history.storeId,
    kind: 'REEVALUATION' as const,
    contextKey: JSON.stringify([
      plan.scenarioId,
      plan.scenarioVersion,
      plan.saved!.resultId,
      'twin-18',
    ]),
  }
  const job: JobSnapshot = {
    scope,
    jobId: 'reeval-job',
    status: 'SUCCEEDED',
    steps: [],
    currentStepLabel: null,
    count: null,
    retryable: false,
    failureReason: null,
    result: { kind: 'SIMULATION_RESULT', id: result.plan.id },
    staleInput: false,
  }
  const receipt = {
    job,
    scenarioId: plan.scenarioId,
    sourceResultId: plan.saved!.resultId,
    scenarioVersion: plan.scenarioVersion,
    twinVersion: 'twin-18',
  }
  const binding: SavedReevaluationBinding = {
    scope,
    scenarioId: plan.scenarioId,
    sourceResultId: plan.saved!.resultId,
    scenarioVersion: plan.scenarioVersion,
    twinVersion: 'twin-18',
    adapter: {
      restore: vi.fn(async () => null),
      read: vi.fn(async () => job),
      retry: vi.fn(async () => ({ job: { ...job, jobId: 'retry-job' }, retryOfJobId: job.jobId })),
    },
    submit: vi.fn(async () => receipt),
    loadResult: vi.fn(async () => result),
  }
  const load = vi.fn().mockResolvedValueOnce(history).mockResolvedValue(updated)
  const activate = vi.fn()
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const mount = (connected = true, freshBinding = false) =>
    render(
      <QueryClientProvider client={client}>
        <HistoryScreen
          businessId={history.businessId}
          storeId={history.storeId}
          load={load}
          loadResult={binding.loadResult}
          activate={activate}
          reevaluation={
            connected
              ? {
                  userId: 'user-1',
                  bind: () =>
                    freshBinding
                      ? { ...binding, loadResult: (request) => binding.loadResult(request) }
                      : binding,
                }
              : undefined
          }
        />
      </QueryClientProvider>,
    )
  return { history, plan, result, updated, job, receipt, binding, load, activate, mount, client }
}
const startButton = () => screen.getByRole('button', { name: '최근 데이터로 다시 계산' })
async function ready() {
  await waitFor(() => expect(startButton()).toBeEnabled())
}
function savedMoney() {
  const detail = screen.getByRole('region', { name: '선택한 계획' })
  return within(detail).getByText('저장할 때 예측').parentElement!.textContent
}

it('does not submit on history GET or plan open; only explicit click starts reevaluation', async () => {
  const f = fixture()
  f.mount()
  await ready()
  expect(f.binding.submit).not.toHaveBeenCalled()
  expect(f.load).toHaveBeenCalledTimes(1)
  const original = savedMoney()
  fireEvent.click(startButton())
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(savedMoney()).toBe(original)
  expect(f.activate).not.toHaveBeenCalled()
  expect(screen.queryByText('현재 적용 중')).not.toBeInTheDocument()
  expect(f.binding.submit).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('button', { name: /최근 결과 보기/ })).toBeEnabled()
})

it('keeps the previous values during intake and prevents rapid double submissions', async () => {
  const f = fixture()
  const pending = deferred<typeof f.receipt>()
  vi.mocked(f.binding.submit).mockReturnValue(pending.promise)
  f.mount()
  await ready()
  const before = savedMoney()
  fireEvent.click(startButton())
  fireEvent.click(startButton())
  expect(f.binding.submit).toHaveBeenCalledTimes(1)
  expect(savedMoney()).toBe(before)
  await act(async () =>
    pending.resolve({ ...f.receipt, job: { ...f.job, status: 'QUEUED', result: null } }),
  )
  expect(await screen.findByText('계산 순서를 기다리고 있어요')).toBeVisible()
  expect(startButton()).toBeDisabled()
})

it('restores completed jobs without submitting another request', async () => {
  const f = fixture()
  vi.mocked(f.binding.adapter.restore).mockResolvedValue(f.job)
  f.mount()
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(f.binding.submit).not.toHaveBeenCalled()
  expect(f.binding.loadResult).toHaveBeenCalled()
})

it('does not repeatedly load completion when the binding factory returns new function references', async () => {
  const f = fixture()
  vi.mocked(f.binding.loadResult)
    .mockResolvedValueOnce(f.result)
    .mockRejectedValue(new Error('unexpected repeated read'))
  f.mount(true, true)
  await ready()
  fireEvent.click(startButton())
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(f.binding.loadResult).toHaveBeenCalledTimes(1)
  expect(f.load).toHaveBeenCalledTimes(2)
})

it('restores a failed job and retries its original input rather than submitting RES-04 again', async () => {
  const f = fixture()
  vi.mocked(f.binding.adapter.restore).mockResolvedValue({
    ...f.job,
    status: 'FAILED',
    result: null,
    failureReason: 'UNAVAILABLE',
    retryable: true,
  })
  f.mount()
  fireEvent.click(await screen.findByRole('button', { name: '같은 조건으로 다시 계산' }))
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(f.binding.adapter.retry).toHaveBeenCalledWith(
    f.binding.scope,
    f.job.jobId,
    expect.any(String),
    expect.any(AbortSignal),
  )
  expect(f.binding.submit).not.toHaveBeenCalled()
})

it('keeps stale warning when data changed during the calculation', async () => {
  const f = fixture()
  f.job.staleInput = true
  f.mount()
  await ready()
  fireEvent.click(startButton())
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(screen.getByText('새 데이터가 있어요. 현재 보이는 결과는 이전 계산이에요.')).toBeVisible()
  expect(screen.getByRole('button', { name: '이 계획을 목표로' })).toBeDisabled()
})

it('opens the completed result in the existing modal and returns to the same history on close', async () => {
  const f = fixture()
  f.mount()
  await ready()
  fireEvent.click(startButton())
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  fireEvent.click(screen.getByRole('button', { name: '계산 결과 보기' }))
  const dialog = await screen.findByRole('dialog')
  expect(dialog).toHaveAccessibleName(`${f.plan.name} · 최근 계산 결과`)
  fireEvent.click(within(dialog).getByRole('button', { name: '닫기' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(screen.getByRole('region', { name: '선택한 계획' })).toBeVisible()
  expect(f.binding.submit).toHaveBeenCalledTimes(1)
})

it('retries only readback after a result fetch failure without another intake', async () => {
  const f = fixture()
  vi.mocked(f.binding.loadResult).mockRejectedValueOnce(new Error('network'))
  f.mount()
  await ready()
  const original = savedMoney()
  fireEvent.click(startButton())
  fireEvent.click(await screen.findByRole('button', { name: '최신 결과 다시 불러오기' }))
  await screen.findByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.')
  expect(f.binding.submit).toHaveBeenCalledTimes(1)
  expect(savedMoney()).toBe(original)
})

it.each([
  'twin',
  'scope',
  'sample',
  'sample-missing',
  'sample-null',
  'sample-zero',
  'run-type',
  'source',
  'result-id',
  'status',
] as const)(
  'rejects mismatched %s in the completed readback and preserves existing values',
  async (field) => {
    const f = fixture()
    if (field === 'twin') f.result.plan.basis.twinVersion = 'wrong-twin'
    if (field === 'scope') f.result.storeId = 'another-store'
    if (field === 'sample') f.result.isSample = true
    if (field === 'sample-missing') Object.assign(f.result, { isSample: undefined })
    if (field === 'sample-null') Object.assign(f.result, { isSample: null })
    if (field === 'sample-zero') Object.assign(f.result, { isSample: 0 })
    if (field === 'run-type') Object.assign(f.result, { runType: 'FINAL' })
    if (field === 'source') f.updated.plans[0]!.saved!.minimumBalance += 1
    if (field === 'result-id') f.updated.plans[0]!.latest!.resultId = 'other-result'
    if (field === 'status') f.updated.plans[0]!.status = 'ACTIVE'
    f.mount()
    await ready()
    const original = savedMoney()
    fireEvent.click(startButton())
    await screen.findByRole('button', { name: '최신 결과 다시 불러오기' })
    expect(savedMoney()).toBe(original)
    expect(screen.queryByRole('button', { name: /최근 결과 보기/ })).not.toBeInTheDocument()
    expect(f.activate).not.toHaveBeenCalled()
    expect(screen.queryByRole('button', { name: '계산 결과 보기' })).not.toBeInTheDocument()
  },
)

it('rejects intake for a different source result', async () => {
  const f = fixture()
  f.receipt.sourceResultId = 'wrong-source'
  f.mount()
  await ready()
  fireEvent.click(startButton())
  await screen.findByText('접수 여부를 확인하지 못했어요')
  expect(f.binding.loadResult).not.toHaveBeenCalled()
})

it.each(['unconnected', 'sample', 'active', 'user', 'scenario'] as const)(
  'does not permit writes for %s context',
  async (type) => {
    const f = fixture()
    if (type === 'sample') f.history.isSample = true
    if (type === 'active') f.plan.status = 'ACTIVE'
    if (type === 'user') f.binding.scope.userId = 'different-user'
    if (type === 'scenario') f.binding.scenarioId = 'different-scenario'
    f.mount(type !== 'unconnected')
    await screen.findByRole('region', { name: '선택한 계획' })
    expect(startButton()).toBeDisabled()
    expect(f.binding.submit).not.toHaveBeenCalled()
    expect(f.binding.adapter.restore).not.toHaveBeenCalled()
  },
)

it('ignores a delayed previous plan result after selecting another plan', async () => {
  const f = fixture()
  const pending = deferred<typeof f.result>()
  f.history.plans.push({ ...structuredClone(f.plan), scenarioId: 'second-plan', name: '다른 계획' })
  vi.mocked(f.binding.loadResult).mockReturnValue(pending.promise)
  f.mount()
  await ready()
  fireEvent.click(startButton())
  await waitFor(() => expect(f.binding.loadResult).toHaveBeenCalled())
  fireEvent.click(screen.getByRole('button', { name: /계획 선택: 다른 계획/ }))
  await act(async () => pending.resolve(f.result))
  expect(
    screen.queryByText('최근 계산 결과를 반영했어요. 저장 당시 결과는 그대로예요.'),
  ).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /최근 결과 보기/ })).not.toBeInTheDocument()
})
