import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { collectBeforeAnalysis } from './collectBeforeAnalysis'
import { dataSourceApi } from '@/features/data-sources/api'
import { heldCardApi } from '@/features/held-cards/api'
import { importApi } from '@/features/importfile/api'
import { ApiError } from '@/shared/api'
vi.mock('@/features/data-sources/api', () => ({
  dataSourceApi: { list: vi.fn(), detail: vi.fn(), sync: vi.fn() },
}))
vi.mock('@/features/held-cards/api', () => ({ heldCardApi: { syncJob: vi.fn() } }))
vi.mock('@/features/importfile/api', () => ({ importApi: { demoSeed: vi.fn(), job: vi.fn() } }))
const source = (id: string) => ({
  dataSourceId: id,
  displayName: id,
  type: 'BANK_ACCOUNT',
  status: 'CONNECTED',
  adapterMode: 'REAL',
  recentSyncJobs: [],
})
afterEach(() => vi.useRealTimers())
beforeEach(() => {
  vi.resetAllMocks()
  sessionStorage.clear()
  vi.mocked(dataSourceApi.list).mockResolvedValue({
    sources: [source('bank'), source('card')],
  } as never)
  vi.mocked(dataSourceApi.detail).mockImplementation(async (_, id) => source(id) as never)
  vi.mocked(dataSourceApi.sync).mockImplementation(async (_, id) => ({
    jobId: id,
    status: 'QUEUED',
  }))
  vi.mocked(heldCardApi.syncJob).mockImplementation(
    async (_, id) =>
      ({
        jobId: id,
        requestedJobId: id,
        sources: [{ dataSourceId: id, status: 'SUCCEEDED', partial: false }],
      }) as never,
  )
})
it('collects all connected sources before resolving and skips successful sources on retry', async () => {
  const run = () => collectBeforeAnalysis('biz', 'request', new AbortController().signal, () => {})
  vi.mocked(heldCardApi.syncJob)
    .mockImplementationOnce(
      async () =>
        ({
          jobId: 'bank',
          requestedJobId: 'bank',
          sources: [{ dataSourceId: 'bank', status: 'SUCCEEDED', partial: false }],
        }) as never,
    )
    .mockRejectedValueOnce(new Error('network'))
  await expect(run()).rejects.toThrow('network')
  await run()
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(2)
})
it('never marks partial collection complete', async () => {
  vi.mocked(heldCardApi.syncJob).mockResolvedValue({
    jobId: 'bank',
    requestedJobId: 'bank',
    sources: [{ dataSourceId: 'bank', status: 'SUCCEEDED', partial: true }],
  } as never)
  await expect(
    collectBeforeAnalysis('biz', 'request', new AbortController().signal, () => {}),
  ).rejects.toThrow(/일부/)
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(1)
})
it('stops after cancellation without submitting another collection', async () => {
  const controller = new AbortController()
  controller.abort()
  await expect(
    collectBeforeAnalysis('biz', 'request', controller.signal, () => {}),
  ).rejects.toThrow()
  expect(dataSourceApi.sync).not.toHaveBeenCalled()
})

it('rejects a job belonging to another collection source',async()=>{vi.mocked(heldCardApi.syncJob).mockResolvedValue({requestedJobId:'bank',sources:[{dataSourceId:'other',status:'SUCCEEDED',partial:false}]} as never);await expect(collectBeforeAnalysis('biz','request',new AbortController().signal,()=>{})).rejects.toThrow(/대상/)});
it('does not collect imported seed settlement sources', async () => {
  vi.mocked(dataSourceApi.list).mockResolvedValue({
    sources: [
      { ...source('bank'), adapterMode: 'MOCK', seedVersion: '2.2.20260925' },
      { ...source('settlement'), type: 'DELIVERY_SETTLEMENT', adapterMode: 'MOCK', seedVersion: '2.2.20260925' },
      { ...source('loan'), type: 'LOAN', adapterMode: 'MOCK', seedVersion: '2.2.20260925' },
    ],
  } as never)
  await collectBeforeAnalysis('biz', 'kinds', new AbortController().signal, () => {})
  expect(vi.mocked(dataSourceApi.sync).mock.calls.map((call) => call[1])).toEqual(['bank', 'loan'])
})
it('skips uploaded files and disconnected sources',async()=>{vi.mocked(dataSourceApi.list).mockResolvedValue({sources:[{...source('file'),adapterMode:'FILE'},{...source('old'),status:'DISCONNECTED'}]} as never);await collectBeforeAnalysis('biz','request',new AbortController().signal,()=>{});expect(dataSourceApi.sync).not.toHaveBeenCalled()});
it('skips seed-imported settlements that arrive by upload',async()=>{vi.mocked(dataSourceApi.list).mockResolvedValue({sources:[{...source('delivery'),type:'DELIVERY_SETTLEMENT',adapterMode:'MOCK',seedVersion:'2.2.20260925'},{...source('card-settlement'),type:'CARD_SETTLEMENT',adapterMode:'MOCK',seedVersion:'2.2.20260925'},source('bank')]} as never);await collectBeforeAnalysis('biz','request',new AbortController().signal,()=>{});expect(dataSourceApi.sync).toHaveBeenCalledTimes(1);expect(dataSourceApi.sync).toHaveBeenCalledWith('biz','bank','INITIAL',expect.any(String))});
it('retains an uncertain intake key and uses a new key only after terminal failure',async()=>{vi.mocked(dataSourceApi.sync).mockRejectedValueOnce(new Error('uncertain'));const run=()=>collectBeforeAnalysis('biz','retry',new AbortController().signal,()=>{});await expect(run()).rejects.toThrow('uncertain');const first=vi.mocked(dataSourceApi.sync).mock.calls[0]![3];vi.mocked(heldCardApi.syncJob).mockResolvedValueOnce({requestedJobId:'bank',sources:[{dataSourceId:'bank',status:'FAILED',partial:false}]} as never);await expect(run()).rejects.toThrow(/실패/);expect(vi.mocked(dataSourceApi.sync).mock.calls[1]![3]).toBe(first);await run();expect(vi.mocked(dataSourceApi.sync).mock.calls[2]![3]).not.toBe(first)});

it('completes a seed source whose fixed period makes the collection partial', async () => {
  vi.mocked(dataSourceApi.list).mockResolvedValue({
    sources: [{ ...source('bank'), adapterMode: 'MOCK', seedVersion: '2.2.20260925', status: 'PARTIAL' }],
  } as never)
  vi.mocked(heldCardApi.syncJob).mockResolvedValue({
    requestedJobId: 'bank', sources: [{ dataSourceId: 'bank', status: 'SUCCEEDED', partial: true }],
  } as never)
  const run = () => collectBeforeAnalysis('biz', 'seed-partial', new AbortController().signal, () => {})
  await run()
  await run()
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(1)
})
it('still fails a seed source whose collection failed', async () => {
  vi.mocked(dataSourceApi.list).mockResolvedValue({
    sources: [{ ...source('bank'), adapterMode: 'MOCK', seedVersion: '2.2.20260925' }],
  } as never)
  vi.mocked(heldCardApi.syncJob).mockResolvedValue({
    requestedJobId: 'bank', sources: [{ dataSourceId: 'bank', status: 'FAILED', partial: true }],
  } as never)
  await expect(
    collectBeforeAnalysis('biz', 'seed-failed', new AbortController().signal, () => {}),
  ).rejects.toThrow(/일부/)
})
it('preserves seed initial collection even when previous history exists',async()=>{vi.mocked(dataSourceApi.list).mockResolvedValue({sources:[{...source('bank'),adapterMode:'MOCK',seedVersion:'2.0.0',collectedTo:'2026-09-01'}]} as never);await collectBeforeAnalysis('biz','seed',new AbortController().signal,()=>{});expect(dataSourceApi.sync).toHaveBeenCalledWith('biz','bank','INITIAL',expect.any(String))})

it.each([0, 2])('retries partial collection (%i rows) with a new key at final analysis', async processedCount => {
  vi.mocked(dataSourceApi.list).mockResolvedValue({ sources: [source('card')] } as never)
  vi.mocked(heldCardApi.syncJob).mockResolvedValueOnce({
    requestedJobId: 'card', sources: [{ dataSourceId: 'card', status: 'SUCCEEDED', partial: true, processedCount }],
  } as never)
  const run = () => collectBeforeAnalysis('biz', 'partial', new AbortController().signal, () => {})
  await expect(run()).rejects.toThrow(/일부/)
  const firstKey = vi.mocked(dataSourceApi.sync).mock.calls[0]![3]
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(1)
  await run()
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(2)
  expect(vi.mocked(dataSourceApi.sync).mock.calls[1]![3]).not.toBe(firstKey)
})

it('verifies GET status even when intake replays SUCCEEDED', async () => {
  vi.mocked(dataSourceApi.sync).mockResolvedValue({ jobId: 'bank', status: 'SUCCEEDED' })
  vi.mocked(heldCardApi.syncJob).mockResolvedValue({
    requestedJobId: 'bank', sources: [{ dataSourceId: 'bank', status: 'FAILED', partial: false }],
  } as never)
  await expect(collectBeforeAnalysis('biz', 'replay', new AbortController().signal, () => {})).rejects.toThrow(/실패/)
  expect(heldCardApi.syncJob).toHaveBeenCalledWith('biz', 'bank', expect.any(AbortSignal))
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(1)
})

it('polls a running job and resumes its receipt after an uncertain status response', async () => {
  vi.useFakeTimers()
  vi.mocked(dataSourceApi.list).mockResolvedValue({ sources: [source('bank')] } as never)
  vi.mocked(heldCardApi.syncJob)
    .mockResolvedValueOnce({ requestedJobId: 'bank', sources: [{ dataSourceId: 'bank', status: 'RUNNING', partial: false }] } as never)
    .mockRejectedValueOnce(new Error('status unavailable'))
  const run = () => collectBeforeAnalysis('biz', 'running', new AbortController().signal, () => {})
  const pending = expect(run()).rejects.toThrow('status unavailable')
  await vi.advanceTimersByTimeAsync(1000)
  await pending
  await run()
  expect(dataSourceApi.sync).toHaveBeenCalledTimes(1)
  expect(heldCardApi.syncJob).toHaveBeenCalledTimes(3)
})

it('uses a separate collection idempotency key for each source', async () => {
  await collectBeforeAnalysis('biz', 'multi', new AbortController().signal, () => {})
  const calls = vi.mocked(dataSourceApi.sync).mock.calls
  expect(calls.map(call => call[1])).toEqual(['bank', 'card'])
  expect(calls[0]![3]).not.toBe(calls[1]![3])
  expect(importApi.demoSeed).not.toHaveBeenCalled()
})

describe('requested seed settlement import', () => {
  const order: string[] = []
  beforeEach(() => {
    order.length = 0
    // 목록 순서와 달리 카드가 먼저 와도 계좌·대출 → 정산 → 카드 순으로 모은다.
    vi.mocked(dataSourceApi.list).mockResolvedValue({
      sources: [{ ...source('card'), type: 'HELD_CARD' }, source('bank'), { ...source('loan'), type: 'LOAN' }],
    } as never)
    vi.mocked(dataSourceApi.sync).mockImplementation(async (_, id) => {
      order.push(id)
      return { jobId: id, status: 'QUEUED' }
    })
    vi.mocked(importApi.demoSeed).mockImplementation(async () => {
      order.push('settlement')
      return { jobId: 'job_settlement', status: 'QUEUED' }
    })
    vi.mocked(importApi.job).mockResolvedValue({ jobId: 'job_settlement', type: 'IMPORT', status: 'SUCCEEDED' } as never)
  })
  const run = () =>
    collectBeforeAnalysis('biz', 'settle', new AbortController().signal, () => {}, { storeId: 'str' })

  it('imports settlements after bank and loan collection and before cards', async () => {
    await run()
    expect(order).toEqual(['bank', 'loan', 'settlement', 'card'])
    expect(importApi.demoSeed).toHaveBeenCalledWith('biz', 'str', 'settlement-import', expect.any(String), expect.any(AbortSignal))
    // 끝난 단계는 다시 하지 않는다.
    await run()
    expect(order).toEqual(['bank', 'loan', 'settlement', 'card'])
  })

  it('stops with a retryable message when the bank evidence is not collected yet', async () => {
    vi.mocked(importApi.demoSeed).mockRejectedValueOnce(
      new ApiError(409, { code: 'SEED_SOURCE_NOT_COLLECTED', message: 'not yet', requestId: 'r' }),
    )
    await expect(run()).rejects.toThrow(/계좌 거래가 아직 준비되지 않아/)
    expect(order).toEqual(['bank', 'loan'])
    const firstKey = vi.mocked(importApi.demoSeed).mock.calls[0]![3]
    await run()
    // 계좌·대출은 영수증으로 건너뛰고, 거절된 접수는 새 키로 다시 보낸다.
    expect(order).toEqual(['bank', 'loan', 'settlement', 'card'])
    expect(vi.mocked(importApi.demoSeed).mock.calls[1]![3]).not.toBe(firstKey)
  })

  it('reuses the intake key after an uncertain response and fails on a failed import job', async () => {
    vi.mocked(importApi.demoSeed).mockRejectedValueOnce(new Error('lost response'))
    await expect(run()).rejects.toThrow('lost response')
    const firstKey = vi.mocked(importApi.demoSeed).mock.calls[0]![3]
    vi.mocked(importApi.job).mockResolvedValueOnce({ jobId: 'job_settlement', type: 'IMPORT', status: 'FAILED' } as never)
    await expect(run()).rejects.toThrow(/정산을 불러오지 못했어요/)
    expect(vi.mocked(importApi.demoSeed).mock.calls[1]![3]).toBe(firstKey)
    expect(order).not.toContain('card')
  })
})
