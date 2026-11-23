import { act, cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { DataSourceGroup } from './DataSourceGroup'

const source = {
  dataSourceId: 'ds_one',
  type: 'BANK_ACCOUNT',
  status: 'CONNECTED',
  adapterMode: 'REAL',
  displayName: '사업용 계좌',
  collectedTo: '2026-09-18',
  lastSucceededAt: '2026-09-18T00:00:00Z',
  transactionCount: 12,
  collectionGaps: [],
}
let responseStatus = 'SUCCEEDED'
let partial = false
let loseReceipt = false
let wrongSource = false
let polls = 0
const renderLine = (p: any) => (
  <div>
    {p.label}
    {p.note}
    {p.value && <span data-tone={p.tone}>{p.value}</span>}
    {p.reason}
    {p.action && (
      <button disabled={p.disabled} onClick={p.onAction}>
        {p.action}
      </button>
    )}
  </div>
)
function start(overrides = {}) {
  useSession.getState().signIn(
    {
      accessToken: 'token',
      refreshToken: 'refresh',
      user: { userId: 'u1', nickname: '사장', email: 'me@example.com' },
    },
    true,
  )
  useSelectedBusiness.getState().select('biz_1')
  const item = { ...source, ...overrides }
  const request = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = String(input)
    if (init.method === 'POST') {
      if (loseReceipt) {
        loseReceipt = false
        throw new TypeError('lost response')
      }
      return Response.json({
        jobId: 'job_one',
        requestId: 'req',
        type: 'INCREMENTAL_SYNC',
        status: 'QUEUED',
        acceptedAt: '2026-09-19T00:00:00Z',
      })
    }
    if (url.includes('/sync-jobs/')) {
      polls++
      return Response.json({
        jobId: 'job_one',
        requestedJobId: 'job_one',
        type: 'INCREMENTAL_SYNC',
        status: responseStatus,
        partial,
        acceptedAt: '2026-09-19T00:00:00Z',
        processedCount: 3,
        sources: [
          {
            dataSourceId: wrongSource ? 'ds_other' : item.dataSourceId,
            status: responseStatus,
            partial,
            processedCount: 3,
            retriable: true,
          },
        ],
      })
    }
    if (url.endsWith('/data-sources')) return Response.json({ sources: [item] })
    return Response.json({ ...item, recentSyncJobs: [] })
  })
  vi.stubGlobal('fetch', request)
  const reconnect = vi.fn()
  const tree = () => (
    <AppProviders>
      <DataSourceGroup
        businessId="biz_1"
        group={item.type === 'HELD_CARD' ? 'held-cards' : 'accounts'}
        renderLine={renderLine}
        onManage={reconnect}
      />
    </AppProviders>
  )
  const view = render(tree())
  return { request, reconnect, view, tree }
}
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  useSelectedBusiness.setState({ businessId: null })
  vi.unstubAllGlobals()
  responseStatus = 'SUCCEEDED'
  partial = false
  loseReceipt = false
  wrongSource = false
  polls = 0
})
async function expand() {
  await userEvent.click(await screen.findByRole('button', { name: '자세히 보기' }))
}

it('waits for refreshed collection evidence before permitting another collection', async () => {
  const { request } = start({ collectedTo: null, lastSucceededAt: null })
  const original = request.getMockImplementation()!
  let detailReads = 0
  let release!: (response: Response) => void
  request.mockImplementation(async (url, init) => {
    if (String(url).endsWith('/data-sources/ds_one') && ++detailReads > 1)
      return new Promise<Response>((resolve) => {
        release = resolve
      })
    return original(url, init)
  })
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  await screen.findByText(/3건 수집 완료/)
  await waitFor(() => expect(release).toBeTypeOf('function'))
  expect(screen.getByRole('button', { name: /지금 받기|수집 요청 다시 확인/ })).toBeDisabled()
  await act(async () => release(Response.json({ ...source, recentSyncJobs: [] })))
  await waitFor(() => expect(screen.getByRole('button', { name: '지금 받기' })).toBeEnabled())
  await userEvent.click(screen.getByRole('button', { name: '지금 받기' }))
  const posts = request.mock.calls.filter(([, init]) => init?.method === 'POST')
  expect(JSON.parse(posts[0]![1]!.body as string).syncType).toBe('INITIAL')
  expect(JSON.parse(posts[1]![1]!.body as string).syncType).toBe('INCREMENTAL')
})

it('collects only the selected source and refreshes evidence, without claiming analysis completion', async () => {
  const { request } = start()
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  expect(await screen.findByText(/3건 수집 완료/)).toBeInTheDocument()
  const posts = request.mock.calls.filter(([, init]) => init?.method === 'POST')
  expect(posts).toHaveLength(1)
  expect(JSON.parse(posts[0]![1]!.body as string)).toEqual({
    syncType: 'INCREMENTAL',
    dataSourceIds: ['ds_one'],
  })
  expect(screen.getByText(/분석 완료를 뜻하지 않아요/)).toBeInTheDocument()
  expect(
    request.mock.calls.filter(([url]) => String(url).endsWith('/data-sources')).length,
  ).toBeGreaterThan(1)
})
it('uses held-card last success rather than unknown coverage for incremental collection', async () => {
  const { request } = start({ type: 'HELD_CARD', collectedTo: null })
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  await screen.findByText(/3건 수집 완료/)
  expect(
    JSON.parse(request.mock.calls.find(([, init]) => init?.method === 'POST')![1]!.body as string)
      .syncType,
  ).toBe('INCREMENTAL')
})
it('reuses an uncertain intake key after collapsing the detail and explicit retry', async () => {
  loseReceipt = true
  const { request } = start()
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  await screen.findByText(/수집 요청을 확인하지 못했어요/)
  await userEvent.click(screen.getByRole('button', { name: '접기' }))
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '수집 요청 다시 확인' }))
  await screen.findByText(/3건 수집 완료/)
  const posts = request.mock.calls.filter(([, init]) => init?.method === 'POST')
  expect(posts).toHaveLength(2)
  expect(new Headers(posts[0]![1]!.headers).get('Idempotency-Key')).toBe(
    new Headers(posts[1]![1]!.headers).get('Idempotency-Key'),
  )
})
it('shows partial success honestly', async () => {
  partial = true
  start()
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  expect(await screen.findByText(/일부 수집/)).toBeInTheDocument()
})
it('rejects a status result for another source', async () => {
  wrongSource = true
  start()
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  expect(await screen.findByText(/수집 상태를 확인하지 못했어요/)).toBeInTheDocument()
  expect(screen.queryByText(/3건 수집 완료/)).not.toBeInTheDocument()
})
it('reconnects a disconnected bank by its existing source ID and does not collect it', async () => {
  const { reconnect, request } = start({ status: 'DISCONNECTED' })
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '다시 연결' }))
  expect(reconnect).toHaveBeenCalledWith('bank', 'ds_one')
  expect(screen.queryByRole('button', { name: '지금 받기' })).not.toBeInTheDocument()
  expect(request.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})
it('stops a running job on logout and never posts again automatically', async () => {
  responseStatus = 'RUNNING'
  const { request } = start()
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  await waitFor(() => expect(polls).toBe(1))
  act(() => useSession.getState().clear())
  expect(await screen.findByText('로그인 후 가게를 선택해 주세요')).toBeInTheDocument()
  expect(request.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
})

it('resumes a grouped job and reports only this source, without submitting another job', async () => {
  const { request } = start({
    recentSyncJobs: [
      { jobId: 'job_one', type: 'INITIAL_SYNC', status: 'RUNNING', processedCount: 0 },
    ],
  })
  const original = request.getMockImplementation()!
  request.mockImplementation(async (url, init) => {
    if (String(url).includes('/sync-jobs/'))
      return Response.json({
        jobId: 'job_one',
        requestedJobId: 'job_one',
        type: 'INITIAL_SYNC',
        status: 'RUNNING',
        partial: true,
        acceptedAt: '2026-09-19T00:00:00Z',
        processedCount: 103,
        sources: [
          {
            dataSourceId: 'ds_one',
            status: 'SUCCEEDED',
            partial: false,
            processedCount: 3,
            retriable: false,
          },
          {
            dataSourceId: 'ds_other',
            status: 'RUNNING',
            partial: true,
            processedCount: 100,
            retriable: true,
          },
        ],
      })
    const response = await original(url, init)
    if (String(url).endsWith('/data-sources/ds_one'))
      return Response.json({
        ...(await response.json()),
        recentSyncJobs: [
          { jobId: 'job_one', type: 'INITIAL_SYNC', status: 'RUNNING', processedCount: 0 },
        ],
      })
    return response
  })
  await expand()
  expect(await screen.findByText(/3건 수집 완료/)).toBeInTheDocument()
  expect(screen.queryByText(/103건 수집 완료/)).not.toBeInTheDocument()
  expect(request.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})

it('drops a delayed status response after a batched business switch', async () => {
  const { request } = start()
  const original = request.getMockImplementation()!
  let resolve!: (r: Response) => void
  request.mockImplementation(async (url, init) =>
    String(url).includes('/sync-jobs/')
      ? new Promise<Response>((r) => {
          resolve = r
        })
      : original(url, init),
  )
  await expand()
  await userEvent.click(await screen.findByRole('button', { name: '지금 받기' }))
  await waitFor(() => expect(resolve).toBeTypeOf('function'))
  act(() => {
    useSelectedBusiness.getState().select('biz_2')
    useSelectedBusiness.getState().select('biz_1')
  })
  await act(async () => resolve(await original('/sync-jobs/job_one', {})))
  expect(screen.queryByText(/3건 수집 완료/)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '자세히 보기' })).toBeInTheDocument()
})

// OQ-060 · Spec 2026-09-26 §3~5 — 서버 상태·출처는 그대로, 화면 표시만 바뀐다.
const seeded = {
  adapterMode: 'MOCK',
  seedVersion: '2.2.20260926',
  status: 'PARTIAL',
  accountNumberMasked: '4689******2401',
  lastSucceededAt: '2026-09-25T20:37:12.587489+09:00',
}
it('shows a collected seed source as connected, with only the masked number and a readable time', async () => {
  start(seeded)
  expect(
    await screen.findByText(/^사업용 계좌4689\*{6}2401마지막 성공 9월 25일 오후 8:37$/),
  ).toBeInTheDocument()
  expect(screen.getByText('연결됨')).toHaveAttribute('data-tone', 'ok')
  expect(screen.queryByText('일부 수집')).not.toBeInTheDocument()
  expect(screen.queryByText(/연결 자료|파일 자료|2026-09-25T/)).not.toBeInTheDocument()
  await expand()
  expect(
    await screen.findByText(/^수집 상세4689\*{6}2401수집 기간 .*마지막 성공 9월 25일 오후 8:37/),
  ).toBeInTheDocument()
  expect(screen.queryByText(/연결 자료|2026-09-25T/)).not.toBeInTheDocument()
  // 연결된 소스와 같이 연결 해제를 할 수 있다.
  expect(screen.getByRole('button', { name: '연결 해제' })).toBeEnabled()
})
it.each([
  ['REAL partial', { ...seeded, adapterMode: 'REAL', seedVersion: null }],
  ['MOCK without seed version', { ...seeded, seedVersion: null }],
  ['seed never collected', { ...seeded, lastSucceededAt: null }],
])('keeps %s as partial collection', async (_, overrides) => {
  start(overrides)
  expect(await screen.findByText('일부 수집')).toHaveAttribute('data-tone', 'warn')
  expect(screen.queryByText('연결됨')).not.toBeInTheDocument()
})
it('formats sync-job finish times in the detail', async () => {
  const { request } = start()
  const original = request.getMockImplementation()!
  request.mockImplementation(async (url, init) =>
    String(url).endsWith('/data-sources/ds_one')
      ? Response.json({
          ...source,
          recentSyncJobs: [
            {
              jobId: 'job_1',
              type: 'INITIAL',
              status: 'SUCCEEDED',
              processedCount: 12,
              finishedAt: '2026-09-25T20:37:12.587489+09:00',
            },
          ],
        })
      : original(url, init),
  )
  await expand()
  expect(await screen.findByText(/SUCCEEDED · 12건 · 9월 25일 오후 8:37/)).toBeInTheDocument()
})
