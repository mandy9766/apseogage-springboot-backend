import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'

const source = {
  dataSourceId: 'ds_1',
  type: 'BANK_ACCOUNT',
  status: 'PARTIAL',
  adapterMode: 'MOCK',
  seedVersion: '1.0.0',
  displayName: '사업용 계좌',
  accountNumberMasked: '110-***-89',
  currentBalance: 123000,
  collectedFrom: '2025-09-01',
  collectedTo: '2026-08-31',
  collectionGaps: [{ from: '2025-01-01', to: '2025-08-31', reason: 'PROVIDER_LIMIT' }],
  transactionCount: 27,
  lastSucceededAt: '2026-09-01T09:00:00+09:00',
  error: { code: 'PARTIAL_DATA', message: '일부 자료 누락', hint: '제공 범위를 확인하세요' },
}
it('shows held cards in their own existing connection section', async () => {
  start([{ ...source, dataSourceId: 'ds_card', type: 'HELD_CARD', displayName: '교육카드', accountNumberMasked: '****1234' }])
  expect(await screen.findByRole('group', { name: '보유 카드' })).toBeInTheDocument()
  expect(await within(screen.getByRole('group', { name: '보유 카드' })).findByText('교육카드')).toBeInTheDocument()
})
let listStatus = 200
let detailStatus = 200
let detailId = 'ds_1'
let disconnected = false
let disconnectStatus = 200
let detailSource: typeof source = source
function start(sources: unknown = [source]) {
  useSession.getState().signIn(
    {
      accessToken: 'token',
      refreshToken: 'refresh',
      user: { userId: 'u1', nickname: '사장', email: 'me@example.com' },
    },
    true,
  )
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = String(input)
    if (init.method === 'DELETE') {
      if (disconnectStatus !== 200) return Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: disconnectStatus })
      disconnected = true
      return Response.json({
        dataSourceId: 'ds_1',
        status: 'DISCONNECTED',
        credentialRevoked: true,
        dataRetention: {
          keptTransactions: 27,
          affectedFeatures: ['잔액 추적'],
          policy: '수집 자료는 보존돼요.',
        },
      })
    }
    if (url.endsWith('/data-sources/ds_1'))
      return Response.json(
        detailStatus === 200
          ? {
              ...detailSource,
              status: disconnected ? 'DISCONNECTED' : detailSource.status,
              dataSourceId: detailId,
              recentSyncJobs: [
                {
                  jobId: 'job_1',
                  type: 'INITIAL',
                  status: 'SUCCEEDED',
                  processedCount: 27,
                  finishedAt: '2026-09-01T09:00:00+09:00',
                },
              ],
            }
          : { code: 'FAIL' },
        { status: detailStatus },
      )
    if (url.endsWith('/data-sources'))
      return Response.json(
        listStatus === 200
          ? {
              sources: url.includes('biz_2')
                ? []
                : disconnected
                  ? [{ ...source, status: 'DISCONNECTED' }]
                  : sources,
            }
          : { code: 'FAIL' },
        { status: listStatus },
      )
    if (url.endsWith('/businesses'))
      return Response.json({
        content: [
          { businessId: 'biz_1', name: '망원', role: 'OWNER' },
          { businessId: 'biz_2', name: '연남', role: 'OWNER' },
        ],
        page: { hasNext: false },
      })
    if (url.endsWith('/auth/identities'))
      return Response.json({ identities: [], identityVerified: false })
    return Response.json({})
  })
  vi.stubGlobal('fetch', fetchMock)
  window.history.replaceState(null, '', '/#mypage')
  render(
    <AppProviders>
      <App />
    </AppProviders>,
  )
  return fetchMock
}
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  useSelectedBusiness.setState({ businessId: null })
  vi.unstubAllGlobals()
  window.localStorage.clear()
  listStatus = 200
  detailStatus = 200
  detailId = 'ds_1'
  disconnected = false
  disconnectStatus = 200
  detailSource = source
})
it('keeps the source connected after failed disconnect and allows an explicit retry', async () => {
  const request = start()
  disconnectStatus = 503
  await screen.findByText('사업용 계좌')
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await userEvent.click(accounts.getByRole('button', { name: '자세히 보기' }))
  await userEvent.click(await accounts.findByRole('button', { name: '연결 해제' }))
  await userEvent.click(accounts.getByRole('button', { name: '자료를 보존하고 해제' }))
  await accounts.findByRole('alert')
  expect(accounts.queryByText('연결 해제됨')).not.toBeInTheDocument()
  expect(request.mock.calls.filter(([, init]) => init?.method === 'DELETE')).toHaveLength(1)
  disconnectStatus = 200
  await userEvent.click(accounts.getByRole('button', { name: '자료를 보존하고 해제' }))
  await accounts.findByText('연결 해제됨')
})
it('disconnects only after confirmation, keeps collected data and refreshes actual status', async () => {
  const request = start()
  await screen.findByText('사업용 계좌')
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await userEvent.click(accounts.getByRole('button', { name: '자세히 보기' }))
  await userEvent.click(await accounts.findByRole('button', { name: '연결 해제' }))
  expect(request.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  await userEvent.click(accounts.getByRole('button', { name: '해제 취소' }))
  expect(request.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  await userEvent.click(accounts.getByRole('button', { name: '연결 해제' }))
  await userEvent.click(accounts.getByRole('button', { name: '자료를 보존하고 해제' }))
  await accounts.findByText('연결 해제됨')
  expect(request.mock.calls.find(([, init]) => init?.method === 'DELETE')?.[0]).toContain(
    '/businesses/biz_1/data-sources/ds_1?keepData=true',
  )
  expect(accounts.queryByRole('button', { name: '연결 해제' })).not.toBeInTheDocument()
})
it('renders DS-01 data, honest modes and collection evidence; DS-03 only on expansion', async () => {
  const fetchMock = start()
  expect(await screen.findByText('사업용 계좌')).toBeInTheDocument()
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  // OQ-060: 시드 꼬리표 없이 계좌번호만, 시각은 읽는 형식으로, 수집한 시드는 연결됨으로 보인다.
  expect(accounts.getByText(/^110-\*\*\*-89마지막 성공 9월 1일 오전 9:00$/)).toBeInTheDocument()
  expect(accounts.queryByText(/연결 자료/)).not.toBeInTheDocument()
  expect(accounts.queryByText(/2026-09-01T09:00/)).not.toBeInTheDocument()
  expect(accounts.getByText('연결됨')).toBeInTheDocument()
  expect(accounts.queryByText('일부 수집')).not.toBeInTheDocument()
  expect(accounts.queryByText(/시연용 자료/)).not.toBeInTheDocument()
  expect(accounts.queryByText(/27건/)).not.toBeInTheDocument()
  expect(accounts.queryByText(/일부 자료 누락/)).not.toBeInTheDocument()
  expect(fetchMock.mock.calls.some(([url]) => String(url).endsWith('/data-sources/ds_1'))).toBe(
    false,
  )
  await userEvent.click(accounts.getByRole('button', { name: '자세히 보기' }))
  expect(await accounts.findByText(/SUCCEEDED · 27건/)).toBeInTheDocument()
  // OQ-060: 시드 버전은 화면에 적지 않는다.
  expect(accounts.queryByText(/자료 버전/)).not.toBeInTheDocument()
  expect(accounts.getByText(/제공 기관의 기간 제한/)).toBeInTheDocument()
  expect(accounts.getByText(/일부 자료 누락/)).toBeInTheDocument()
})
it('hides old source on business switch and never falls back to fake data', async () => {
  start()
  await screen.findByText('사업용 계좌')
  act(() => useSelectedBusiness.getState().select('biz_2'))
  await waitFor(() => expect(screen.queryByText('사업용 계좌')).not.toBeInTheDocument())
  await waitFor(() => expect(screen.getByText('연결한 계좌가 없어요')).toBeInTheDocument())
})
it('hides successful cached list after refetch failure and retries', async () => {
  start()
  await screen.findByText('사업용 계좌')
  listStatus = 503
  await act(async () => {
    await queryClient.invalidateQueries({ queryKey: ['data-sources'] })
  })
  await waitFor(() => expect(screen.queryByText('사업용 계좌')).not.toBeInTheDocument())
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  expect(accounts.getByText('자료 연결 정보를 불러오지 못했어요')).toBeInTheDocument()
  listStatus = 200
  await userEvent.click(accounts.getByRole('button', { name: '다시 시도' }))
  expect(await screen.findByText('사업용 계좌')).toBeInTheDocument()
})
it('shows detail failure without cached jobs and retries', async () => {
  start()
  await screen.findByText('사업용 계좌')
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await userEvent.click(accounts.getByRole('button', { name: '자세히 보기' }))
  await accounts.findByText(/SUCCEEDED · 27건/)
  detailStatus = 503
  await act(async () => {
    await queryClient.invalidateQueries({ queryKey: ['data-source'] })
  })
  await waitFor(() => expect(accounts.queryByText(/SUCCEEDED · 27건/)).not.toBeInTheDocument())
  expect(accounts.getByText('상세 정보를 불러오지 못했어요')).toBeInTheDocument()
  detailStatus = 200
  await userEvent.click(accounts.getByRole('button', { name: '다시 시도' }))
  expect(await accounts.findByText(/SUCCEEDED · 27건/)).toBeInTheDocument()
})

it('keeps FILE/POS and REAL accounts distinct and never sends mutation requests', async () => {
  const fetchMock = start([
    { ...source, adapterMode: 'REAL', seedVersion: null },
    {
      ...source,
      dataSourceId: 'ds_file',
      type: 'POS',
      adapterMode: 'FILE',
      seedVersion: null,
      displayName: '업로드 매출',
      accountNumberMasked: null,
    },
  ])
  await waitFor(() => expect(screen.getByText('업로드 매출')).toBeInTheDocument())
  // OQ-060: 파일 꼬리표 없이, 가져오기에 성공한 POS 파일은 연결됨으로 보인다.
  const sales = within(screen.getByRole('group', { name: '카드 단말기' }))
  expect(sales.getByText(/^마지막 성공 9월 1일 오전 9:00$/)).toBeInTheDocument()
  // 안내문 "파일 자료는 …" 은 꼬리표가 아니다.
  expect(sales.queryByText(/파일 자료(?!는)/)).toBeNull()
  expect(sales.getByText('연결됨')).toBeInTheDocument()
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  expect(accounts.getByText(/실제 연결/)).toBeInTheDocument()
  // 실제 연결의 일부 수집은 그대로 일부 수집이다.
  expect(accounts.getByText('일부 수집')).toBeInTheDocument()
  expect(screen.queryByText(/시연용 자료/)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '계좌 추가' })).toBeEnabled()
  expect(screen.getAllByRole('button', { name: '지금 받기' }).every(button => button.hasAttribute('disabled'))).toBe(true)
  expect(
    fetchMock.mock.calls.filter(([url]) => String(url).includes('/data-sources')).length,
  ).toBeGreaterThan(0)
})

it('opens the existing bank picker from MyPage and returns without starting analysis', async () => {
  const request = start()
  await screen.findByText('사업용 계좌')
  await userEvent.click(screen.getByRole('button', { name: '계좌 추가' }))
  expect(await screen.findByText('불러온 계좌 중에서 골라주세요')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '마이페이지로 돌아가기' }))
  expect(await screen.findByText('사업용 계좌')).toBeInTheDocument()
  expect(request.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})

it('opens held-card selection and drops that screen on business change', async () => {
  start()
  await screen.findByText('사업용 계좌')
  await userEvent.click(screen.getByRole('button', { name: '카드 추가' }))
  expect(await screen.findByText('가게에서 쓰는 카드도 골라주세요')).toBeInTheDocument()
  act(() => useSelectedBusiness.getState().select('biz_2'))
  await waitFor(() => expect(screen.queryByText('가게에서 쓰는 카드도 골라주세요')).not.toBeInTheDocument())
  expect(await screen.findByText('연결한 계좌가 없어요')).toBeInTheDocument()
})

it('closes connection management even on a batched business A to B to A switch', async () => {
  start(); await screen.findByText('사업용 계좌')
  await userEvent.click(screen.getByRole('button', { name: '카드 추가' }))
  await screen.findByText('가게에서 쓰는 카드도 골라주세요')
  act(() => { useSelectedBusiness.getState().select('biz_2'); useSelectedBusiness.getState().select('biz_1') })
  await waitFor(() => expect(screen.queryByText('가게에서 쓰는 카드도 골라주세요')).not.toBeInTheDocument())
})

it('reconnects only the chosen held card and returns to MyPage before explicit collection', async () => {
  const card = { ...source, type: 'HELD_CARD', adapterMode: 'REAL', status: 'DISCONNECTED', displayName: '교육카드' }
  const request = start([card])
  const original = request.getMockImplementation()!
  request.mockImplementation(async (url, init = {}) => {
    if (String(url).endsWith('/data-sources/ds_1')) return Response.json({ ...card, recentSyncJobs: [] })
    if (String(url).endsWith('/held-cards')) return Response.json({ provenance: 'EDUCATIONAL_PROVIDER', cards: [
      { selectionToken: 'pick1', expiresAt: '2099-01-01T00:00:00Z', issuerName: '선택카드', cardName: '업무카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: 'ds_1', connectionStatus: 'DISCONNECTED' },
      { selectionToken: 'pick2', expiresAt: '2099-01-01T00:00:00Z', issuerName: '다른카드', cardName: '개인카드', numberMasked: '****5678', withdrawalWeekday: 2, connectedSourceId: 'ds_other', connectionStatus: 'DISCONNECTED' },
    ] })
    if (String(url).endsWith('/held-card-reconnection')) { card.status = 'CONNECTED'; return Response.json({ dataSourceId: 'ds_1', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' }) }
    return original(url, init)
  })
  const group = within(await screen.findByRole('group', { name: '보유 카드' }))
  await userEvent.click(await group.findByRole('button', { name: '자세히 보기' }))
  await userEvent.click(await group.findByRole('button', { name: '다시 연결' }))
  await userEvent.click(await screen.findByRole('checkbox', { name: /선택카드.*1234/ }))
  expect(screen.queryByRole('button', { name: /다른카드.*5678/ })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
  await screen.findByText('교육카드')
  const posts = request.mock.calls.filter(([, init]) => init?.method === 'POST')
  expect(posts).toHaveLength(1)
  expect(String(posts[0]![0])).toContain('/data-sources/ds_1/held-card-reconnection')
  expect(JSON.parse(posts[0]![1]!.body as string)).toEqual({ selectionToken: 'pick1' })
  expect(await screen.findByText(/연결한 카드의 자세히 보기에서/)).toBeInTheDocument()
})

it('does not offer a skip or successful continuation when the reconnect card is missing', async () => {
  const card = { ...source, type: 'HELD_CARD', adapterMode: 'REAL', status: 'DISCONNECTED', displayName: '교육카드' }
  const request = start([card]); const original = request.getMockImplementation()!
  request.mockImplementation(async (url, init) => {
    if (String(url).endsWith('/data-sources/ds_1')) return Response.json({ ...card, recentSyncJobs: [] })
    if (String(url).endsWith('/held-cards')) return Response.json({ provenance: 'EDUCATIONAL_PROVIDER', cards: [] })
    return original(url, init)
  })
  const group = within(await screen.findByRole('group', { name: '보유 카드' }))
  await userEvent.click(await group.findByRole('button', { name: '자세히 보기' }))
  await userEvent.click(await group.findByRole('button', { name: '다시 연결' }))
  expect(await screen.findByText(/재연결할 카드를 찾지 못했어요/)).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /카드 없이 넘어가기/ })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '마이페이지로 돌아가기' })).toBeEnabled()
  expect(request.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
})
it('isolates a new login from cached data even with the same selected business', async () => {
  start()
  await screen.findByText('사업용 계좌')
  listStatus = 503
  act(() =>
    useSession.getState().signIn(
      {
        accessToken: 'new-token',
        refreshToken: 'new-refresh',
        user: { userId: 'u2', nickname: '다른 사장', email: null },
      },
      true,
    ),
  )
  await waitFor(() => expect(screen.queryByText('사업용 계좌')).not.toBeInTheDocument())
  await waitFor(() =>
    expect(
      within(screen.getByRole('group', { name: '계좌' })).getByText(
        '자료 연결 정보를 불러오지 못했어요',
      ),
    ).toBeInTheDocument(),
  )
})
it('initial failure provides retry and a genuine empty response stays empty', async () => {
  listStatus = 503
  start([])
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await accounts.findByText('자료 연결 정보를 불러오지 못했어요')
  expect(accounts.queryByText('연결한 계좌가 없어요')).not.toBeInTheDocument()
  listStatus = 200
  await userEvent.click(accounts.getByRole('button', { name: '다시 시도' }))
  await waitFor(() => expect(accounts.getByText('연결한 계좌가 없어요')).toBeInTheDocument())
})

it('treats malformed source lists as failure rather than empty', async () => {
  start(null)
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await accounts.findByText('자료 연결 정보를 불러오지 못했어요')
  expect(accounts.queryByText('연결한 계좌가 없어요')).not.toBeInTheDocument()
})
it('rejects a detail response for a different source', async () => {
  detailId = 'ds_other'
  start()
  await screen.findByText('사업용 계좌')
  const accounts = within(screen.getByRole('group', { name: '계좌' }))
  await userEvent.click(accounts.getByRole('button', { name: '자세히 보기' }))
  await accounts.findByText('상세 정보를 불러오지 못했어요')
  expect(accounts.queryByText(/SUCCEEDED · 27건/)).not.toBeInTheDocument()
})
it('shows an imported FILE source as connected without offering disconnect', async () => {
  const file = {
    ...source,
    type: 'POS',
    status: 'DISCONNECTED',
    adapterMode: 'FILE',
    seedVersion: null,
    accountNumberMasked: null,
    error: null,
  }
  detailSource = { ...file, dataSourceId: 'ds_1', displayName: '가져온 POS' } as unknown as typeof source
  start([
    { ...file, dataSourceId: 'ds_1', displayName: '가져온 POS' },
    { ...file, dataSourceId: 'ds_new', displayName: '안 가져온 POS', lastSucceededAt: null },
  ])
  const sales = within(await screen.findByRole('group', { name: '카드 단말기' }))
  await sales.findByText('가져온 POS')
  const connected = sales.getByText('연결됨')
  expect(connected).toHaveStyle({ color: 'var(--money-in)' })
  expect(sales.getAllByText('연결 해제됨')).toHaveLength(1)
  await userEvent.click(sales.getAllByRole('button', { name: '자세히 보기' })[0]!)
  await sales.findByText(/SUCCEEDED · 27건/)
  expect(sales.queryByRole('button', { name: '연결 해제' })).not.toBeInTheDocument()
})
