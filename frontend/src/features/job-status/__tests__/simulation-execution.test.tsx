import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { SimulationExecution, type SimulationRunBinding } from '../SimulationExecution'
import { scopeKey, type JobSnapshot } from '../model'
import { demoComparison } from '@/features/result-comparison/sample'

const scope = {
  userId: 'user-a',
  businessId: 'biz-a',
  storeId: 'store-a',
  kind: 'SIMULATION',
  contextKey: 'saved-scenario-v7-twin18',
} as const
function job(patch: Partial<JobSnapshot> = {}): JobSnapshot {
  return {
    scope,
    jobId: 'job-1',
    status: 'QUEUED',
    steps: [],
    currentStepLabel: null,
    count: null,
    retryable: false,
    failureReason: null,
    result: null,
    staleInput: false,
    ...patch,
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}
const complete = () =>
  job({ status: 'SUCCEEDED', result: { kind: 'SIMULATION_RESULT', id: 'result-1' } })
function setup(patch: Partial<SimulationRunBinding> = {}, onOpenResult?: (resultId: string) => void, fullScreen = false) {
  const binding: SimulationRunBinding = {
    scope,
    scenarioVersion: '7',
    twinVersion: '18',
    adapter: {
      restore: vi.fn(async () => null),
      read: vi.fn(async () => job()),
      retry: vi.fn(async () => ({ job: job({ jobId: 'job-2' }), retryOfJobId: 'job-1' })),
    },
    submit: vi.fn(async () => ({ job: job(), scenarioVersion: '7', twinVersion: '18' })),
    loadResult: vi.fn(async () => ({
      ...demoComparison,
      isSample: false,
      businessId: 'biz-a',
      storeId: 'store-a',
      scenarioVersion: '7',
      plan: {
        ...demoComparison.plan,
        id: 'result-1',
        basis: { ...demoComparison.plan.basis, twinVersion: '18' },
      },
      baseline: {
        ...demoComparison.baseline,
        basis: { ...demoComparison.baseline.basis, twinVersion: '18' },
      },
    })),
    ...patch,
  }
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const ui = (b: SimulationRunBinding) => (
    <QueryClientProvider client={client}>
      <SimulationExecution binding={b} onOpenResult={onOpenResult} fullScreen={fullScreen}>
        {({ start, blocked, panel, result }) => (
          <>
            {result || (
              <>
                <button disabled={blocked} onClick={start}>
                  실행
                </button>
                {panel}
              </>
            )}
          </>
        )}
      </SimulationExecution>
    </QueryClientProvider>
  )
  const view = render(ui(binding))
  return { binding, client, ...view, change: (b: SimulationRunBinding) => view.rerender(ui(b)) }
}
async function tick(ms = 1) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms)
  })
}
beforeEach(() => {
  vi.useFakeTimers()
  sessionStorage.clear()
})
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.useRealTimers()
})

it('복원 조회가 끝나기 전 새 실행을 접수하지 않는다', async () => {
  const pending = deferred<JobSnapshot | null>()
  const x = setup({
    adapter: { restore: () => pending.promise, read: async () => job(), retry: vi.fn() },
  })
  expect(screen.getByRole('button', { name: '실행' })).toBeDisabled()
  expect(x.binding.submit).not.toHaveBeenCalled()
  pending.resolve(null)
  await tick()
  expect(screen.getByRole('button', { name: '실행' })).toBeEnabled()
})
it('빠른 중복 클릭은 접수를 한 번만 보내고 접수 후 상태를 표시한다', async () => {
  const pending = deferred<{ job: JobSnapshot; scenarioVersion: string; twinVersion: string }>()
  const x = setup({ submit: vi.fn(() => pending.promise) })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  expect(x.binding.submit).toHaveBeenCalledTimes(1)
  expect(screen.getByText('계산을 접수하고 있어요')).toBeInTheDocument()
  pending.resolve({ job: job(), scenarioVersion: '7', twinVersion: '18' })
  await tick()
  expect(screen.getByText('계산 순서를 기다리고 있어요')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '실행' })).toBeDisabled()
})
it('접수 응답 유실 후 새로고침해도 같은 키로 접수를 다시 확인한다', async () => {
  const submit = vi
    .fn()
    .mockRejectedValueOnce(new Error('private response'))
    .mockResolvedValue({ job: job(), scenarioVersion: '7', twinVersion: '18' })
  const first = setup({ submit })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  await tick()
  const key = submit.mock.calls[0]![0]
  expect(screen.queryByText('private response')).not.toBeInTheDocument()
  first.unmount()
  first.client.clear()
  setup({ submit })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '접수 다시 확인' }))
  await tick()
  expect(submit.mock.calls[1]![0]).toBe(key)
  expect(screen.getByText('계산 순서를 기다리고 있어요')).toBeInTheDocument()
})
it('기존 완료 Job을 복원해 결과 조회만 하고 새로운 계산을 만들지 않는다', async () => {
  const x = setup({
    adapter: { restore: async () => complete(), read: async () => complete(), retry: vi.fn() },
  })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '계산 결과 보기' }))
  await tick()
  expect(x.binding.loadResult).toHaveBeenCalledWith(
    expect.objectContaining({ businessId: 'biz-a', storeId: 'store-a', resultId: 'result-1' }),
  )
  expect(x.binding.submit).not.toHaveBeenCalled()
  expect(screen.getByRole('heading', { name: '작년과 겹쳐 보기' })).toBeInTheDocument()
  expect(screen.queryByText('결과를 불러오지 못했어요')).not.toBeInTheDocument()
})
it.each(['sample', 'version', 'twin', 'id'])('잘못된 %s 결과를 표시하지 않는다', async (reason) => {
  const x = setup({
    adapter: { restore: async () => complete(), read: async () => complete(), retry: vi.fn() },
  })
  const good = await x.binding.loadResult({
    businessId: 'biz-a',
    storeId: 'store-a',
    resultId: 'result-1',
    signal: new AbortController().signal,
  })
  vi.mocked(x.binding.loadResult).mockResolvedValue({
    ...good!,
    ...(reason === 'sample' ? { isSample: true } : {}),
    ...(reason === 'version' ? { scenarioVersion: '8' } : {}),
    plan: {
      ...good!.plan,
      ...(reason === 'id' ? { id: 'result-other' } : {}),
      basis: { ...good!.plan.basis, ...(reason === 'twin' ? { twinVersion: '19' } : {}) },
    },
  })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '계산 결과 보기' }))
  await tick()
  expect(screen.getByText('결과를 불러오지 못했어요')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '다시 불러오기' }))
  await tick()
  expect(x.binding.submit).not.toHaveBeenCalled()
})
it('다른 맥락의 접수 응답을 진행 작업으로 채택하지 않는다', async () => {
  setup({
    submit: async () => ({
      job: job({ scope: { ...scope, businessId: 'other' } }),
      scenarioVersion: '7',
      twinVersion: '18',
    }),
  })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  await tick()
  expect(screen.getByRole('button', { name: '접수 다시 확인' })).toBeInTheDocument()
  expect(screen.queryByText('계산 순서를 기다리고 있어요')).not.toBeInTheDocument()
})
it('브라우저 저장소가 차단되면 멱등 키 없이 계산을 요청하지 않는다', async () => {
  const x = setup()
  await tick()
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
    throw new Error('denied')
  })
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  await tick()
  expect(x.binding.submit).not.toHaveBeenCalled()
  expect(screen.getByText(/브라우저 저장 기능/)).toBeInTheDocument()
})
it('저장소 읽기가 복구되면 기존 접수 키를 재사용하고 덮어쓰지 않는다', async () => {
  const storageKey = `apseogage:simulation-intake:v1:${scopeKey(scope)}`
  sessionStorage.setItem(storageKey, 'previous-uncertain-key')
  const read = Storage.prototype.getItem
  let denied = true
  vi.spyOn(Storage.prototype, 'getItem').mockImplementation(function (this: Storage, key) {
    if (key === storageKey && denied) throw new Error('temporarily unavailable')
    return read.call(this, key)
  })
  const x = setup()
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '접수 다시 확인' }))
  await tick()
  expect(x.binding.submit).not.toHaveBeenCalled()
  denied = false
  fireEvent.click(screen.getByRole('button', { name: '접수 다시 확인' }))
  await tick()
  expect(x.binding.submit).toHaveBeenCalledWith('previous-uncertain-key', expect.any(AbortSignal))
})
it.each([
  ['INPUT', '계획에 빠지거나 맞지 않는 값이 있어요. 입력 내용을 확인해 주세요.'],
  ['CONNECTION', '연결된 곳에서 자료를 받지 못했어요. 연결 상태를 확인해 주세요.'],
  ['UNAVAILABLE', '계산 서비스에 일시적인 문제가 있어요. 잠시 후 다시 확인해 주세요.'],
] as const)('실패 원인 %s를 사용자 행동으로 안내한다', async (failureReason, message) => {
  setup({
    adapter: {
      restore: async () => job({ status: 'FAILED', failureReason }),
      read: async () => job(),
      retry: vi.fn(),
    },
  })
  await tick()
  expect(screen.getByText(message)).toBeInTheDocument()
})
it('실패한 계산은 새 접수가 아닌 기존 Job의 안전한 재시도를 사용한다', async () => {
  const retry = vi.fn(async () => ({ job: job({ jobId: 'job-2' }), retryOfJobId: 'job-1' }))
  const x = setup({
    adapter: {
      restore: async () => job({ status: 'FAILED', retryable: true }),
      read: async () => job(),
      retry,
    },
  })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '같은 조건으로 다시 계산' }))
  await tick()
  expect(retry).toHaveBeenCalledWith(scope, 'job-1', expect.any(String), expect.any(AbortSignal))
  expect(x.binding.submit).not.toHaveBeenCalled()
  expect(screen.getByText('계산 순서를 기다리고 있어요')).toBeInTheDocument()
})
it('진행률 총량이 없으면 백분율을 만들지 않는다', async () => {
  setup({
    adapter: {
      restore: async () =>
        job({
          status: 'RUNNING',
          currentStepLabel: '월별 흐름 계산',
          count: { processed: 2, total: null, unitLabel: '개월' },
        }),
      read: async () => job(),
      retry: vi.fn(),
    },
  })
  await tick()
  expect(screen.getByText('월별 흐름 계산')).toBeInTheDocument()
  expect(screen.getByText('2개월 처리')).toBeInTheDocument()
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
  expect(screen.queryByText(/%|초 남음/)).not.toBeInTheDocument()
})
it('다른 결과 유형이나 빈 결과 ID로 결과 화면을 열지 않는다', async () => {
  setup({
    adapter: {
      restore: async () => job({ status: 'SUCCEEDED', result: { kind: 'TWIN', id: 'twin-1' } }),
      read: async () => job(),
      retry: vi.fn(),
    },
  })
  await tick()
  expect(screen.queryByRole('button', { name: '계산 결과 보기' })).not.toBeInTheDocument()
  expect(screen.getByText(/결과 정보를 확인하지 못했어요/)).toBeInTheDocument()
})

it('접수 후 새로고침은 저장된 Job ID를 조회하고 다시 접수하지 않는다', async () => {
  const first = setup()
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  await tick()
  first.unmount()
  first.client.clear()
  const next = setup()
  await tick()
  expect(next.binding.adapter.read).toHaveBeenCalledWith(scope, 'job-1', expect.any(AbortSignal))
  expect(next.binding.adapter.restore).not.toHaveBeenCalled()
  expect(next.binding.submit).not.toHaveBeenCalled()
  expect(screen.getByText('계산 순서를 기다리고 있어요')).toBeInTheDocument()
})
it('접수 중 다른 사업장으로 바뀌면 늦은 응답을 채택하지 않는다', async () => {
  const pending = deferred<{ job: JobSnapshot; scenarioVersion: string; twinVersion: string }>()
  const submit = vi.fn<SimulationRunBinding['submit']>(() => pending.promise)
  const x = setup({ submit })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  x.change({ ...x.binding, scope: { ...scope, businessId: 'biz-b' } })
  await tick()
  expect(submit.mock.calls[0]![1].aborted).toBe(true)
  pending.resolve({ job: complete(), scenarioVersion: '7', twinVersion: '18' })
  await tick()
  expect(screen.queryByRole('button', { name: '계산 결과 보기' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '실행' })).toBeEnabled()
})
it('접수 응답이 다른 Twin 버전이면 결과를 채택하지 않는다', async () => {
  setup({ submit: async () => ({ job: complete(), scenarioVersion: '7', twinVersion: '19' }) })
  await tick()
  fireEvent.click(screen.getByRole('button', { name: '실행' }))
  await tick()
  expect(screen.getByRole('button', { name: '접수 다시 확인' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '계산 결과 보기' })).not.toBeInTheDocument()
})
it('조회 실패를 계산 실패로 바꾸거나 새 접수를 허용하지 않는다', async () => {
  const restore = vi.fn().mockRejectedValueOnce(new Error('private')).mockResolvedValue(job())
  const x = setup({ adapter: { restore, read: async () => job(), retry: vi.fn() } })
  await tick()
  expect(screen.getByRole('button', { name: '실행' })).toBeDisabled()
  expect(screen.queryByRole('button', { name: '같은 조건으로 다시 계산' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '상태 다시 확인' }))
  await tick()
  expect(screen.getByText('계산 순서를 기다리고 있어요')).toBeInTheDocument()
  expect(x.binding.submit).not.toHaveBeenCalled()
})

it('성공한 실제 결과 ID만 결과 경로로 전달한다', async () => {
 const open = vi.fn()
 const x = setup({adapter: {restore: async()=>complete(), read: async()=>complete(), retry: vi.fn()}}, open)
 await tick()
 expect(screen.queryByRole('button', {name: '계산 결과 보기'})).not.toBeInTheDocument()
 expect(open).toHaveBeenCalledWith('result-1')
 expect(x.binding.loadResult).not.toHaveBeenCalled()
})

it('결과 보기 한 번으로 전용 로딩 후 결과로 자동 이동한다', async () => {
  const pending = deferred<{job: JobSnapshot; scenarioVersion: string; twinVersion: string}>()
  const open = vi.fn()
  const x = setup({submit: vi.fn(() => pending.promise)}, open, true)
  await tick()
  fireEvent.click(screen.getByRole('button', {name:'실행'}))
  expect(screen.queryByRole('button', {name:'실행'})).not.toBeInTheDocument()
  expect(screen.getByText('계산을 접수하고 있어요')).toBeVisible()
  expect(screen.queryByText(/연결한 금융기관/)).not.toBeInTheDocument()
  pending.resolve({job:complete(),scenarioVersion:'7',twinVersion:'18'})
  await tick()
  expect(open).toHaveBeenCalledExactlyOnceWith('result-1')
  expect(screen.queryByRole('button',{name:'계산 결과 보기'})).not.toBeInTheDocument()
  x.change({...x.binding})
  await tick()
  expect(open).toHaveBeenCalledTimes(1)
})

it('결과에서 배치로 돌아오면 자동 이동을 반복하지 않고 기존 결과를 다시 열 수 있다', async () => {
  const open = vi.fn()
  const adapter = {restore: async()=>complete(),read: async()=>complete(),retry:vi.fn()}
  const first = setup({adapter},open,true)
  await tick()
  expect(open).toHaveBeenCalledTimes(1)
  first.unmount(); first.client.clear()
  const next = setup({adapter},open,true)
  await tick()
  expect(open).toHaveBeenCalledTimes(1)
  fireEvent.click(screen.getByRole('button',{name:'실행'}))
  expect(open).toHaveBeenCalledTimes(2)
  expect(next.binding.submit).not.toHaveBeenCalled()
})

it('열람 기록 저장 용량이 부족해도 뒤로 가기 이력으로 자동 이동 반복을 막는다', async () => {
  const original = Storage.prototype.setItem
  vi.spyOn(Storage.prototype,'setItem').mockImplementation(function(this: Storage,key,value){
    if(key.endsWith(':opened-result')) throw new Error('quota')
    return original.call(this,key,value)
  })
  const open=vi.fn()
  const adapter={restore:async()=>complete(),read:async()=>complete(),retry:vi.fn()}
  const first=setup({adapter},open,true)
  await tick()
  expect(open).toHaveBeenCalledTimes(1)
  first.unmount();first.client.clear()
  setup({adapter},open,true)
  await tick()
  expect(open).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('button',{name:'실행'})).toBeEnabled()
  window.history.replaceState(null,'')
})
