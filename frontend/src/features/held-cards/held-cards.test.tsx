import { afterEach, expect, it, vi } from 'vitest'
import { heldCardApi, seedPartialNotice } from './api'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useSession } from '@/features/auth'
import { DataSourceGroup } from '@/features/data-sources/DataSourceGroup'
import { HeldCardHistory } from './HeldCardHistory'

afterEach(() => vi.unstubAllGlobals())

it('allows collected synthetic partial evidence to continue with a warning, never zero or failed work', () => {
  expect(seedPartialNotice({ status: 'SUCCEEDED', partial: true, processedCount: 12 }, true)).toContain('일부 자료 12건')
  expect(seedPartialNotice({ status: 'SUCCEEDED', partial: true, processedCount: 0 }, true)).toBeNull()
  expect(seedPartialNotice({ status: 'FAILED', partial: true, processedCount: 12 }, true)).toBeNull()
  expect(seedPartialNotice({ status: 'SUCCEEDED', partial: true, processedCount: 12 }, false)).toBeNull()
})

it('requires seed metadata but accepts real responses without nullable metadata', async () => {
  const response = { cards: [], provenance: 'TEST_FIXTURE', datasetVersion: '2.0.0', manifestHash: 'a'.repeat(64) }
  const fetcher = vi.fn(async () => Response.json(response))
  vi.stubGlobal('fetch', fetcher)
  expect((await heldCardApi.candidates('biz_seed', new AbortController().signal)).provenance).toBe('TEST_FIXTURE')
  fetcher.mockImplementation(async () => Response.json({ cards: [], provenance: 'TEST_FIXTURE', datasetVersion: '2.0.0' }))
  await expect(heldCardApi.candidates('biz_seed', new AbortController().signal)).rejects.toThrow()
})

it('shows synthetic origin and pages and filters stored two-year card history', async () => {
  useSession.getState().signIn({ accessToken: 'seed-token', refreshToken: 'refresh', user: { userId: 'usr_seed', nickname: 'owner', email: null } }, false)
  const calls: URL[] = []
  vi.stubGlobal('fetch', vi.fn(async (path: string) => {
    const url = new URL(path, 'http://localhost')
    calls.push(url)
    const bills = url.pathname.endsWith('held-card-bills')
    return Response.json({ dataSourceId: 'ds_seed', items: bills ? [] : [{ transactionId: 'tx_' + url.search, date: '2024-09-03', time: '10:30:00', merchantName: '합성 원두 도매', categoryName: '원두', amount: 220000, status: 'APPROVED', billed: true, paymentStatus: 'PAID' }], page: Number(url.searchParams.get('page') ?? 0), size: 20, totalElements: bills ? 0 : 41, provenance: 'TEST_FIXTURE', datasetVersion: '2.0.0', manifestHash: 'a'.repeat(64), coverageStatus: 'UNKNOWN', analysisApplied: false })
  }))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><HeldCardHistory businessId="biz_seed" sourceId="ds_seed" /></QueryClientProvider>)
  expect(await screen.findByText(/^확보 범위 미확인 · 분석 미반영$/)).toBeInTheDocument()
  expect(screen.queryByText(/테스트 자료 기반|버전 2.0.0|교육용 금융망 자료/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '승인 내역 다음 페이지' }))
  expect(await screen.findByText('승인 내역 2페이지')).toBeInTheDocument()
  expect(calls.some(url => url.searchParams.get('page') === '1')).toBe(true)
  fireEvent.change(screen.getByLabelText('카드 조회 월'), { target: { value: '2024-09' } })
  expect(await screen.findByText('승인 내역 1페이지')).toBeInTheDocument()
  expect(calls.some(url => url.pathname.endsWith('held-card-transactions') && url.searchParams.get('from') === '2024-09-01' && url.searchParams.get('to') === '2024-09-30')).toBe(true)
  useSession.getState().clear()
})

it('reads real candidates without substituting preview cards on an empty response', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ cards: [], provenance: 'EDUCATIONAL_PROVIDER' }), { status: 200, headers: { 'Content-Type': 'application/json' } })))
  expect((await heldCardApi.candidates('biz_1', new AbortController().signal)).cards).toEqual([])
})
it('connects a candidate with the same receipt key and starts the existing INITIAL sync', async () => {
  const calls: { url: string; init: RequestInit }[] = []
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string, init: RequestInit) => {
    calls.push({ url, init })
    const value = url.endsWith('/sync-jobs') ? { jobId: 'job_1', requestId: 'req_1', type: 'INITIAL_SYNC', status: 'QUEUED', acceptedAt: '2026-09-18T00:00:00Z' } : { dataSourceId: 'ds_1', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' }
    return Promise.resolve(new Response(JSON.stringify(value), { status: 200, headers: { 'Content-Type': 'application/json' } }))
  }))
  await heldCardApi.connect('biz_1', 'token_1', 'receipt_1')
  await heldCardApi.sync('biz_1', 'ds_1', 'receipt_2')
  expect(new Headers(calls[0]!.init.headers).get('Idempotency-Key')).toBe('receipt_1')
  expect(calls[1]!.init.body).toBe(JSON.stringify({ syncType: 'INITIAL', dataSourceIds: ['ds_1'] }))
})
it('keeps partial and per-source status from the public SYNC status DTO', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({
    jobId: 'job_1', requestedJobId: 'job_1', type: 'INITIAL_SYNC', status: 'SUCCEEDED',
    partial: true, acceptedAt: '2026-09-18T00:00:00Z', completedAt: '2026-09-18T00:01:00Z',
    processedCount: 0, sources: [{ dataSourceId: 'ds_1', status: 'SUCCEEDED', partial: true, processedCount: 0, errorCode: 'PROVIDER_UNAVAILABLE', retriable: true }],
  })))
  const status = await heldCardApi.syncJob('biz_1', 'job_1', new AbortController().signal)
  expect(status.partial).toBe(true)
  expect(status.processedCount).toBe(0)
  expect(status.sources[0]?.errorCode).toBe('PROVIDER_UNAVAILABLE')
})
it.each(['RUNNING', 'SUCCEEDED'])('decodes %s status when nullable wire fields are omitted', async state => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({
    jobId: 'job_1', requestedJobId: 'job_1', type: 'INITIAL_SYNC', status: state,
    partial: false, acceptedAt: '2026-09-18T00:00:00Z', processedCount: 0,
    ...(state === 'SUCCEEDED' ? { completedAt: '2026-09-18T00:01:00Z' } : {}),
    sources: [{ dataSourceId: 'ds_1', status: state, partial: false, processedCount: 0, retriable: false }],
  })))
  const result = await heldCardApi.syncJob('biz_1', 'job_1', new AbortController().signal)
  expect(result.status).toBe(state)
  expect(result.partial).toBe(false)
  expect(result.processedCount).toBe(0)
  expect(result.sources[0]?.processedCount).toBe(0)
})
it('rejects a status response that omits mandatory partial metadata', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({
    jobId: 'job_1', requestedJobId: 'job_1', type: 'INITIAL_SYNC', status: 'SUCCEEDED',
    acceptedAt: '2026-09-18T00:00:00Z', completedAt: '2026-09-18T00:01:00Z', processedCount: 0,
    sources: [{ dataSourceId: 'ds_1', status: 'SUCCEEDED', partial: false, processedCount: 0, retriable: false }],
  })))
  await expect(heldCardApi.syncJob('biz_1', 'job_1', new AbortController().signal)).rejects.toThrow()
})
it('reads stored approvals and bills without fabricating payment dates', async () => {
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string) => Promise.resolve(new Response(JSON.stringify({ dataSourceId: 'ds_1', items: url.endsWith('held-card-bills') ? [{ month: '2026-09', week: 2, billingDate: '2026-09-14', totalAmount: 30000, status: 'UNPAID', paymentDate: null, paymentTime: null }] : [{ transactionId: 'tx_1', date: '2026-09-12', time: '10:00:00', merchantName: null, categoryName: null, amount: 30000, status: 'APPROVED', billed: false, paymentStatus: 'UNPAID' }], page: 0, size: 20, totalElements: 1, provenance: 'EDUCATIONAL_PROVIDER', coverageStatus: 'UNKNOWN', analysisApplied: false }), { status: 200, headers: { 'Content-Type': 'application/json' } }))))
  const signal = new AbortController().signal
  expect((await heldCardApi.transactions('biz_1', 'ds_1', signal)).items[0]!.amount).toBe(30000)
  expect((await heldCardApi.bills('biz_1', 'ds_1', signal)).items[0]!.paymentDate).toBeNull()
})
it('groups a held card apart from settlement sales and opens stored history', async () => {
  useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', nickname: 'owner', email: null } }, false)
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url.endsWith('/data-sources')) return Response.json({ sources: [{ dataSourceId: 'ds_1', type: 'HELD_CARD', status: 'CONNECTED', adapterMode: 'REAL', displayName: '교육카드', accountNumberMasked: '****1234', currentBalance: null, collectedFrom: null, collectedTo: null, collectionGaps: [], transactionCount: 1, lastSucceededAt: null, error: null }] })
    if (url.endsWith('/data-sources/ds_1')) return Response.json({ dataSourceId: 'ds_1', type: 'HELD_CARD', status: 'CONNECTED', adapterMode: 'REAL', displayName: '교육카드', accountNumberMasked: '****1234', currentBalance: null, collectedFrom: null, collectedTo: null, collectionGaps: [], transactionCount: 1, lastSucceededAt: null, error: null, recentSyncJobs: [] })
    if (url.endsWith('held-card-transactions')) return Response.json({ dataSourceId: 'ds_1', items: [{ transactionId: 'tx_1', date: '2026-09-12', time: '10:00:00', merchantName: null, categoryName: null, amount: 30000, status: 'APPROVED', billed: false, paymentStatus: 'UNPAID' }], page: 0, size: 20, totalElements: 1, provenance: 'EDUCATIONAL_PROVIDER', coverageStatus: 'UNKNOWN', analysisApplied: false })
    if (url.endsWith('held-card-bills')) return Response.json({ dataSourceId: 'ds_1', items: [], page: 0, size: 20, totalElements: 0, provenance: 'EDUCATIONAL_PROVIDER', coverageStatus: 'UNKNOWN', analysisApplied: false })
    throw new Error(url)
  }))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const line = ({ label, action, onAction }: { label: string; action?: string; onAction?: () => void }) => <div>{label}{action && <button onClick={onAction}>{action}</button>}</div>
  render(<QueryClientProvider client={client}><DataSourceGroup businessId="biz_1" group="held-cards" renderLine={line} /></QueryClientProvider>)
  expect(await screen.findByText('교육카드')).toBeInTheDocument()
  await act(async () => { screen.getByRole('button', { name: '자세히 보기' }).click() })
  expect(await screen.findByText(/30,000원/)).toBeInTheDocument()
  expect(screen.getByText(/교육용 금융망 자료/)).toBeInTheDocument()
  expect(screen.getByText('표시 1건 / 저장 1건')).toBeInTheDocument()
  useSession.getState().clear()
})
it('does not reuse one user held-card history for another authenticated user', async () => {
  useSession.getState().signIn({ accessToken: 'token_A', refreshToken: 'refresh', user: { userId: 'usr_A', nickname: 'A', email: null } }, false)
  let amount = 30000
  const fetcher = vi.fn(async (url: string) => Response.json({ dataSourceId: 'ds_1', items: url.endsWith('held-card-bills') ? [] : [{ transactionId: 'tx_1', date: '2026-09-12', time: '10:00:00', merchantName: null, categoryName: null, amount, status: 'APPROVED', billed: false, paymentStatus: 'UNPAID' }], page: 0, size: 20, totalElements: 1, provenance: 'EDUCATIONAL_PROVIDER', coverageStatus: 'UNKNOWN', analysisApplied: false }))
  vi.stubGlobal('fetch', fetcher)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><HeldCardHistory businessId="biz_1" sourceId="ds_1" /></QueryClientProvider>)
  expect(await screen.findByText(/30,000원/)).toBeInTheDocument()
  amount = 50000
  await act(async () => { useSession.getState().signIn({ accessToken: 'token_B', refreshToken: 'refresh', user: { userId: 'usr_B', nickname: 'B', email: null } }, false) })
  expect(await screen.findByText(/50,000원/)).toBeInTheDocument()
  expect(fetcher).toHaveBeenCalledTimes(4)
  useSession.getState().clear()
})

/**
 * 서버가 null 필드를 통째로 빼고 보낸다 (default-property-inclusion: non_null).
 * 키를 필수로 보면 200 으로 잘 받은 카드 목록이 "불러오지 못했어요" 가 된다 (S15P21A308-473).
 */
it('아직 연결되지 않은 카드처럼 null 필드가 빠진 응답도 읽는다', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({
    cards: [{
      selectionToken: 'u3iEXPN5susOoMdEOnTCdMbZbgtyoKIwsUI18', expiresAt: '2026-09-21T02:13:22Z',
      issuerName: 'KB국민카드', cardName: 'SSAFY 스마일카드', numberMasked: '************5987', withdrawalWeekday: 2,
    }],
    provenance: 'EDUCATIONAL_PROVIDER',
  })))
  const result = await heldCardApi.candidates('biz_1', new AbortController().signal)
  expect(result.cards).toHaveLength(1)
  expect(result.cards[0]?.connectedSourceId ?? null).toBeNull()
})

it('청구·거래 내역도 null 필드가 빠진 응답을 읽는다', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({
    dataSourceId: 'ds_1', page: 0, size: 20, totalElements: 1,
    provenance: 'EDUCATIONAL_PROVIDER', coverageStatus: 'UNKNOWN', analysisApplied: false,
    items: [{ transactionId: 'tx_1', date: '2026-09-20', time: '120000', amount: 1200, status: 'APPROVED', billed: false, paymentStatus: 'UNBILLED' }],
  })))
  const page = await heldCardApi.transactions('biz_1', 'ds_1', new AbortController().signal)
  expect(page.items[0]?.merchantName ?? null).toBeNull()
})
