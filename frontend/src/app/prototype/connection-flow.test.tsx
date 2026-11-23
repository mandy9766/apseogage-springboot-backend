import { act, cleanup, fireEvent, render as renderUI, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactElement } from 'react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth/session'
import { useSelectedBusiness } from '@/features/business'
import { PrototypeV7App } from './PrototypeV7App'

const render = (ui: ReactElement) => renderUI(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>{ui}</QueryClientProvider>)
const candidate = { selectionToken: 'opaque', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }
const status = (partial: boolean, processedCount: number, state = 'SUCCEEDED') => ({
  jobId: 'job_1', requestedJobId: 'job_1', type: 'INITIAL_SYNC', status: state, partial,
  acceptedAt: '2026-09-18T00:00:00Z', ...(state === 'RUNNING' ? {} : { completedAt: '2026-09-18T00:01:00Z' }), processedCount,
  sources: [{ dataSourceId: 'ds_1', status: state, partial, processedCount, ...(partial ? { errorCode: 'PROVIDER_UNAVAILABLE' } : {}), retriable: partial }],
})

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  useSession.getState().clear()
  useSelectedBusiness.getState().clear()
  sessionStorage.clear()
  window.location.hash = ''
})
beforeEach(() => {
  window.scrollTo = vi.fn()
})

describe('연결 시연 화면의 안내와 복귀', () => {
  // Collection failure/replay/polling regressions now live in collectBeforeAnalysis.test.ts.
  it('live card step shows only API candidates and never sample cards', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_1')
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards: [{ selectionToken: 'opaque', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '가게', role: 'OWNER' }] })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    expect(await screen.findByRole('checkbox', { name: /교육카드.*1234/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /신한카드.*3391/ })).not.toBeInTheDocument()
  })
  it('live card connects without collecting before final analysis', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_1')
    const requests: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      requests.push(url)
      if (url.endsWith('/held-cards')) return Response.json({ cards: [{ selectionToken: 'opaque', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) return Response.json({ dataSourceId: 'ds_1', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })
      if (url.endsWith('/sync-jobs')) return Response.json({ jobId: 'job_1', requestId: 'req_1', type: 'INITIAL_SYNC', status: 'SUCCEEDED', acceptedAt: '2026-09-18T00:00:00Z' })
      if (url.endsWith('/sync-jobs/job_1')) return Response.json(status(false, 0))
      if (url.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '가게', role: 'OWNER' }] })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await waitFor(() => expect(requests.some(url => url.endsWith('/held-card-connections'))).toBe(true))
    expect(requests.some(url => url.includes('/sync-jobs'))).toBe(false)
    expect(screen.getByText('배달 정산 파일을 올려주세요')).toBeInTheDocument()
  })
  it('live card load failure remains an error with retry and never displays sample cards', async () => {
    useSelectedBusiness.getState().select('biz_1')
    vi.stubGlobal('fetch', vi.fn(async () => { throw new TypeError('offline') }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    expect(await screen.findByRole('alert')).toHaveTextContent('보유 카드를 불러오지 못했어요')
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /신한카드/ })).not.toBeInTheDocument()
  })
  it('retries the same card connection intent with the same idempotency key', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const keys: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards: [{ selectionToken: 'opaque', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) { keys.push(new Headers(init?.headers).get('Idempotency-Key')!); if (keys.length === 1) throw new TypeError('lost response'); return Response.json({ dataSourceId: 'ds_1', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' }) }
      if (url.endsWith('/sync-jobs')) return Response.json({ jobId: 'job_1', requestId: 'req_1', type: 'INITIAL_SYNC', status: 'SUCCEEDED', acceptedAt: '2026-09-18T00:00:00Z' })
      if (url.endsWith('/sync-jobs/job_1')) return Response.json(status(false, 0))
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await waitFor(() => expect(keys).toHaveLength(2))
    expect(keys[0]).toBe(keys[1])
  })
  it('does not start sync for a delayed A connection after A to B to A selection', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_A')
    let finishConnect!: (value: Response) => void
    const pendingConnect = new Promise<Response>(resolve => { finishConnect = resolve })
    const requests: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      requests.push(url)
      if (url.endsWith('/held-cards')) return Response.json({ cards: [{ selectionToken: 'token_A', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) return pendingConnect
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await waitFor(() => expect(requests.some(url => url.endsWith('/held-card-connections'))).toBe(true))
    await act(async () => { useSelectedBusiness.getState().select('biz_B') })
    await act(async () => { useSelectedBusiness.getState().select('biz_A') })
    await act(async () => { finishConnect(Response.json({ dataSourceId: 'ds_A', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })) })
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(requests.some(url => url.endsWith('/sync-jobs'))).toBe(false)
  })
  it('recovers a fresh card intent when A to B to A is batched before the old connect returns', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_A')
    let finishOld!: (response: Response) => void
    const oldConnect = new Promise<Response>(resolve => { finishOld = resolve })
    let candidateReads = 0
    const syncBodies: string[] = []
    const connectKeys: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      if (url.endsWith('/held-cards')) {
        candidateReads++
        const old = candidateReads === 1
        return Response.json({ cards: [{ selectionToken: old ? 'old_token' : 'new_token', expiresAt: '2099-01-01T00:00:00Z', issuerName: old ? '이전카드' : '새카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      }
      if (url.endsWith('/held-card-connections')) {
        connectKeys.push(new Headers(init?.headers).get('Idempotency-Key')!)
        return JSON.parse(String(init?.body)).selectionToken === 'old_token' ? oldConnect : Response.json({ dataSourceId: 'ds_new', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })
      }
      if (url.endsWith('/sync-jobs')) { syncBodies.push(String(init?.body)); return Response.json({ jobId: 'job_new', requestId: 'req_new', type: 'INITIAL_SYNC', status: 'SUCCEEDED', acceptedAt: '2026-09-18T00:00:00Z' }) }
      if (url.endsWith('/sync-jobs/job_new')) return Response.json({ ...status(false, 0), jobId: 'job_new', requestedJobId: 'job_new' })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /이전카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await waitFor(() => expect(connectKeys).toHaveLength(1))
    await act(async () => { useSelectedBusiness.getState().select('biz_B'); useSelectedBusiness.getState().select('biz_A') })
    expect(await screen.findByRole('checkbox', { name: /새카드.*1234/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /카드 없이 넘어가기/ })).toBeEnabled()
    await act(async () => { finishOld(Response.json({ dataSourceId: 'ds_old', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })) })
    expect(syncBodies).toHaveLength(0)
    await user.click(screen.getByRole('checkbox', { name: /새카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    expect(await screen.findByText('배달 정산 파일을 올려주세요')).toBeInTheDocument()
    expect(syncBodies).toHaveLength(0)
    expect(connectKeys[1]).not.toBe(connectKeys[0])
  })
  it('invalidates the card intent for a batched authenticated-user A to B to A switch', async () => {
    const signIn = (userId: string) => useSession.getState().signIn({ accessToken: `token_${userId}`, refreshToken: 'refresh', user: { userId, email: null, nickname: 'owner' } }, false)
    signIn('usr_A')
    useSelectedBusiness.getState().select('biz_A')
    let finishOld!: (response: Response) => void
    const oldConnect = new Promise<Response>(resolve => { finishOld = resolve })
    let reads = 0
    const syncBodies: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      if (url.endsWith('/held-cards')) {
        reads++
        return Response.json({ cards: [{ selectionToken: reads === 1 ? 'old_token' : 'new_token', expiresAt: '2099-01-01T00:00:00Z', issuerName: reads === 1 ? '이전카드' : '새카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      }
      if (url.endsWith('/held-card-connections')) return JSON.parse(String(init?.body)).selectionToken === 'old_token' ? oldConnect : Response.json({ dataSourceId: 'ds_new', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })
      if (url.endsWith('/sync-jobs')) { syncBodies.push(String(init?.body)); return Response.json({ jobId: 'job_new', requestId: 'req_new', type: 'INITIAL_SYNC', status: 'SUCCEEDED', acceptedAt: '2026-09-18T00:00:00Z' }) }
      if (url.endsWith('/sync-jobs/job_new')) return Response.json({ ...status(false, 0), jobId: 'job_new', requestedJobId: 'job_new' })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /이전카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await act(async () => {
      signIn('usr_B'); signIn('usr_A')
      expect(useSelectedBusiness.getState().businessId).toBeNull()
      // Restore validated membership in this same batched transition.
      useSelectedBusiness.getState().select('biz_A')
    })
    expect(await screen.findByRole('checkbox', { name: /새카드.*1234/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /카드 없이 넘어가기/ })).toBeEnabled()
    await act(async () => { finishOld(Response.json({ dataSourceId: 'ds_old', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })) })
    expect(syncBodies).toHaveLength(0)
  })
  it('ignores delayed connection success after business and authenticated-user scope changes', async () => {
    useSession.getState().signIn({ accessToken: 'token_A', refreshToken: 'refresh', user: { userId: 'usr_A', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_A')
    let finishSync!: (value: Response) => void
    const pendingSync = new Promise<Response>(resolve => { finishSync = resolve })
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards: [{ selectionToken: 'token_A', expiresAt: '2099-01-01T00:00:00Z', issuerName: '교육카드', cardName: '가게카드', numberMasked: '****1234', withdrawalWeekday: 2, connectedSourceId: null, connectionStatus: null }], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) return pendingSync
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    render(<PrototypeV7App />)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await waitFor(() => expect(screen.getByRole('button', { name: /카드 연결을 확인하는 중/ })).toBeDisabled())
    await act(async () => { useSelectedBusiness.getState().select('biz_B') })
    await act(async () => { useSession.getState().signIn({ accessToken: 'token_B', refreshToken: 'refresh', user: { userId: 'usr_B', email: null, nickname: 'other' } }, false) })
    await act(async () => { useSelectedBusiness.getState().select('biz_A') })
    await act(async () => { finishSync(Response.json({ dataSourceId: 'ds_A', type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })) })
    expect(screen.queryByText('배달 정산 파일을 올려주세요')).not.toBeInTheDocument()
  })
  it('계좌 선택 자리는 공개 API 목록을 표시하고 예시 계좌로 대체하지 않는다', async () => {
    useSelectedBusiness.getState().select('biz_account')
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      if (url.endsWith('/data-sources')) return new Response(JSON.stringify({ sources: [] }), { status: 200 })
      if (url.endsWith('/bank-accounts?provider=SSAFY_FINANCE')) return new Response(JSON.stringify({ accounts: [
        { accountId: 'opaque-account', bankName: '실제조회은행', accountNumberMasked: '110-***-89', accountType: 'CHECKING', balance: 1234, connected: false },
      ] }), { status: 200 })
      throw new Error(url)
    }))
    window.location.hash = 'connect-bank'
    render(<PrototypeV7App />)
    expect(await screen.findByRole('checkbox', { name: /실제조회은행/ })).toBeInTheDocument()
    expect(screen.queryByText(/8,320,000|24,000,000|2026.08.28 14:04/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /계좌 확인 시작/ })).toBeDisabled()
  })
  it('금융 기술 정보 대신 모으는 모습과 조회 전용 범위를 보여준다', () => {
    window.location.hash = 'connect-fin'
    render(<PrototypeV7App />)
    expect(screen.getByText('계좌와 카드를 한 번에 불러올게요')).toBeInTheDocument()
    // 설명표를 대신하는 모션. 그림이므로 대체 텍스트로만 읽힌다.
    expect(screen.getByRole('img', { name: /계좌와 카드가 한 벌로 모이는/ })).toBeInTheDocument()
    // FR-DATA-024 — 조회만 하고 송금 권한이 없다는 표시는 그림으로 대신할 수 없다.
    expect(screen.getByText('조회 전용 · 송금·출금 권한 없음')).toBeInTheDocument()
    expect(screen.queryByText(/기관코드|사용자 인증키|발급 대기/)).not.toBeInTheDocument()
  })

  it('동의하기 전에는 다음으로 넘어가지 않고, 동의해야 계좌 단계로 간다', async () => {
    window.location.hash = 'connect-fin'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    await user.click(screen.getByRole('button', { name: '한 번에 불러오기' }))
    expect(screen.getByText('자료를 가져오기 전에 동의가 필요해요')).toBeInTheDocument()

    // 동의 전: 버튼이 잠겨 있고 눌러도 단계가 그대로다.
    const next = screen.getByRole('button', { name: '동의하고 계속하기' })
    expect(next).toBeDisabled()
    await user.click(next)
    expect(screen.getByText('자료를 가져오기 전에 동의가 필요해요')).toBeInTheDocument()

    // 동의는 모달 안에서만 할 수 있다.
    await user.click(screen.getByRole('button', { name: /개인정보 수집·이용 동의/ }))
    await user.click(await screen.findByRole('button', { name: '필수 동의하기' }))
    await user.click(screen.getByRole('button', { name: '동의하고 계속하기' }))
    expect(screen.queryByText('자료를 가져오기 전에 동의가 필요해요')).not.toBeInTheDocument()
  })

  it('동의문 모달을 닫기만 하면 동의로 치지 않는다', async () => {
    window.location.hash = 'connect-fin'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: '한 번에 불러오기' }))
    await user.click(screen.getByRole('button', { name: /개인정보 수집·이용 동의/ }))

    await user.click(await screen.findByRole('button', { name: '닫기' }))
    expect(screen.queryByRole('heading', { name: '개인정보 수집·이용 동의' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '동의하고 계속하기' })).toBeDisabled()
  })

  it('동의문이 길면 끝까지 내려야 동의 버튼이 나온다', async () => {
    window.location.hash = 'connect-fin'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: '한 번에 불러오기' }))
    await user.click(screen.getByRole('button', { name: /개인정보 수집·이용 동의/ }))

    const scroller = (await screen.findByText('수집하는 항목')).closest('section')!.parentElement!
    // jsdom 은 레이아웃을 계산하지 않는다. 스크롤이 생긴 상태를 직접 만든다.
    Object.defineProperty(scroller, 'scrollHeight', { configurable: true, value: 1000 })
    Object.defineProperty(scroller, 'clientHeight', { configurable: true, value: 300 })
    scroller.scrollTo = vi.fn(({ top }: ScrollToOptions) => {
      Object.defineProperty(scroller, 'scrollTop', { configurable: true, value: top })
      fireEvent.scroll(scroller)
    }) as never
    fireEvent.scroll(scroller)

    expect(screen.getByRole('button', { name: '아래로 내리기' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '필수 동의하기' })).not.toBeInTheDocument()

    // 한 화면씩 내려간다. 바닥에 닿으면 동의 버튼으로 바뀐다.
    await user.click(screen.getByRole('button', { name: '아래로 내리기' }))
    expect(scroller.scrollTop).toBe(300)
    await user.click(screen.getByRole('button', { name: '아래로 내리기' }))
    await user.click(screen.getByRole('button', { name: '아래로 내리기' }))
    expect(await screen.findByRole('button', { name: '필수 동의하기' })).toBeInTheDocument()
  })

  it('동의문은 교육용 금융망 출처와 조회 전용 범위를 밝힌다', async () => {
    window.location.hash = 'connect-fin'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: '한 번에 불러오기' }))
    await user.click(screen.getByRole('button', { name: /개인정보 수집·이용 동의/ }))

    // 요약표에도 같은 출처가 있으므로, 모달에만 있는 문장으로 확인한다.
    expect(await screen.findByText(/실제 금융기관이 아니며/)).toBeInTheDocument()
    expect(screen.getByText(/앞서가게는 송금·출금·결제 권한을 갖지 않으며/)).toBeInTheDocument()
    expect(screen.getByText(/동의하지 않을 수 있습니다/)).toBeInTheDocument()
    // 마이데이터 사업자 문구를 빌려 쓰지 않는다 — 우리가 하지 않는 일이다.
    expect(screen.queryByText(/마이데이터|한국신용정보원|251개 기관/)).not.toBeInTheDocument()
  })

  it('카드 연결이 터져도 계좌 화면에서 멈추지 않는다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards: [candidate], provenance: 'EDUCATIONAL_PROVIDER' })
      // 연결 자체가 깨진 응답을 준다 — 예전에는 여기서 체인이 끊겨 화면이 그대로 섰다.
      if (url.endsWith('/held-card-connections')) return Response.json({ unexpected: true })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))

    // 오류를 보여주고 다시 시도할 자리를 준다. 조용히 멈추지 않는다.
    expect(await screen.findByRole('alert')).toBeInTheDocument()
  })

  it('이미 연결된 계좌도 매번 1원 인증을 거치되 연결을 다시 만들지는 않는다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const calls: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      const path = new URL(url, 'http://x').pathname
      if (init?.method === 'POST') calls.push(path)
      if (url.includes('/bank-accounts')) return Response.json({
        accounts: [{ accountId: 'a1', bankName: '한국은행', accountNumberMasked: '0013****2095', accountType: 'CHECKING', balance: 1000012, connected: true }],
      })
      if (url.endsWith('/data-sources')) return Response.json({
        sources: [{ dataSourceId: 'ds_01M2DQHG9VVM5YTAMW9M05N2NX', type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED', accountNumberMasked: '0013****2095', collectedTo: '2026-09-01' }],
      })
      if (path.endsWith('/bank-account-verifications')) return Response.json({
        verificationId: 'av_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'PENDING', challengeHint: '거래내역을 확인해 주세요',
        challengeCode: '1234', attemptsRemaining: 5, expiresAt: '2099-01-01T00:00:00Z',
      })
      if (path.includes('/bank-account-verifications/') && path.endsWith('/verify')) return Response.json({
        verificationId: 'av_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'VERIFIED', usableUntil: '2099-01-01T00:00:00Z',
      })
      if (path.includes('/data-sources/ds_')) return Response.json({
        dataSourceId: 'ds_01M2DQHG9VVM5YTAMW9M05N2NX', type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED',
        accountNumberMasked: '0013****2095', collectedTo: '2026-09-01', recentSyncJobs: [],
      })
      if (url.endsWith('/held-cards')) return Response.json({ cards: [], provenance: 'EDUCATIONAL_PROVIDER' })
      return Response.json({})
    }))
    window.location.hash = 'connect-bank'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    await user.click(await screen.findByRole('checkbox', { name: /0013\*\*\*\*2095/ }))
    await user.click(screen.getByRole('button', { name: '계좌 확인 시작' }))

    // 이미 연결된 계좌인데도 인증번호 입력이 뜬다.
    expect(await screen.findByLabelText('인증번호')).toBeInTheDocument()
    expect(calls.some(p => p.endsWith('/bank-account-verifications'))).toBe(true)
    // 연결을 새로 만들거나 덮어쓰지 않는다 — 그랬다면 409 가 난다.
    expect(calls.some(p => p.endsWith('/data-sources') || p.endsWith('/reconnect'))).toBe(false)
  })

  it('계좌를 여러 개 고르면 지금 몇 번째 계좌를 확인하는지 밝힌다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const accounts = [
      { accountId: 'a1', bankName: '한국은행', accountNumberMasked: '0012****5222', accountType: 'CHECKING', balance: 990001, connected: false },
      { accountId: 'a2', bankName: '한국은행', accountNumberMasked: '0013****2095', accountType: 'CHECKING', balance: 1000012, connected: false },
    ]
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      if (url.includes('/bank-accounts')) return Response.json({ accounts })
      if (url.endsWith('/data-sources')) return Response.json({ sources: [] })
      if (url.endsWith('/held-cards')) return Response.json({ cards: [], provenance: 'EDUCATIONAL_PROVIDER' })
      if (new URL(url, 'http://x').pathname.endsWith('/bank-account-verifications')) return Response.json({
        verificationId: 'av_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'PENDING', challengeHint: '거래내역을 확인해 주세요',
        attemptsRemaining: 5, expiresAt: '2099-01-01T00:00:00Z',
      })
      return Response.json({})
    }))
    window.location.hash = 'connect-bank'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    await user.click(await screen.findByRole('checkbox', { name: /0012\*\*\*\*5222/ }))
    await user.click(screen.getByRole('checkbox', { name: /0013\*\*\*\*2095/ }))
    // 고르는 동안은 아직 확인 중인 계좌가 없다.
    expect(screen.queryByText(/2개 중 1번째/)).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '계좌 확인 시작' }))

    // 확인에 들어가면 목록은 접히고, 1원을 받은 계좌를 짚어 준다.
    expect(await screen.findByLabelText('인증번호')).toBeInTheDocument()
    // 접힌 목록에도 같은 계좌가 있으므로 확인 카드 안으로 좁힌다.
    const card = within(screen.getByText('계좌 주인인지 확인할게요').closest('section')!)
    expect(card.getByText('한국은행 0012****5222')).toBeInTheDocument()
    expect(card.getByText('2개 중 1번째')).toBeInTheDocument()
    expect(screen.getByText('선택한 계좌 2개')).toBeInTheDocument()
  })

  it('계좌 단계에서 카드 후보도 함께 불러온다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const seen: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      seen.push(new URL(url, 'http://x').pathname)
      if (url.endsWith('/held-cards')) return Response.json({ cards: [candidate], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.includes('/bank-accounts')) return Response.json({ accounts: [] })
      if (url.endsWith('/data-sources')) return Response.json({ sources: [] })
      return Response.json({})
    }))
    window.location.hash = 'connect-bank'
    render(<PrototypeV7App />)

    // 카드 단계로 넘어가지 않았는데도 보유 카드를 이미 조회한다.
    await waitFor(() => expect(seen.some(p => p.endsWith('/held-cards'))).toBe(true))
    expect(seen.some(p => p.endsWith('/bank-accounts'))).toBe(true)
  })

  it('선택한 카드만 연결하고 분석 전 수집을 시작하지 않는다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const second = { ...candidate, selectionToken: 'opaque-2', numberMasked: '****5678' }
    const syncKeys: string[] = []
    const connectKeys: string[] = []
    let made = 0
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards: [candidate, second], provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) {
        connectKeys.push(new Headers(init?.headers).get('Idempotency-Key')!)
        return Response.json({ dataSourceId: `ds_${++made}`, type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })
      }
      if (url.endsWith('/sync-jobs')) {
        syncKeys.push(new Headers(init?.headers).get('Idempotency-Key')!)
        return Response.json({ jobId: 'job_1', requestId: 'req_1', type: 'INITIAL_SYNC', status: 'SUCCEEDED', acceptedAt: '2026-09-18T00:00:00Z' })
      }
      if (url.includes('/sync-jobs/job_1')) return Response.json(status(false, 3))
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    // 선택하지 않은 카드는 연결하지 않고, 거래 수집은 마지막 분석까지 보류한다.
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await screen.findByText('배달 정산 파일을 올려주세요')

    expect(connectKeys).toHaveLength(1)
    expect(syncKeys).toHaveLength(0)
    expect(new Set(connectKeys).size).toBe(connectKeys.length)
    expect(new Set(syncKeys).size).toBe(syncKeys.length)
  })

  it('카드를 여러 장 고르면 고른 장수만큼 카드마다 다른 키로 연결한다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const cards = [candidate, { ...candidate, selectionToken: 'opaque-2', numberMasked: '****5678' }, { ...candidate, selectionToken: 'opaque-3', numberMasked: '****9012' }]
    const connected: { token: string; key: string }[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      if (url.endsWith('/held-cards')) return Response.json({ cards, provenance: 'EDUCATIONAL_PROVIDER' })
      if (url.endsWith('/held-card-connections')) {
        connected.push({ token: JSON.parse(String(init?.body)).selectionToken, key: new Headers(init?.headers).get('Idempotency-Key')! })
        return Response.json({ dataSourceId: `ds_${connected.length}`, type: 'HELD_CARD', nextAction: 'INITIAL_SYNC' })
      }
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    const user = userEvent.setup()
    render(<PrototypeV7App />)

    // 한 장을 고르면 다른 카드가 꺼지던 동작이 없다 — 고른 두 장이 함께 켜져 있다.
    await user.click(await screen.findByRole('checkbox', { name: /교육카드.*1234/ }))
    await user.click(screen.getByRole('checkbox', { name: /교육카드.*9012/ }))
    expect(screen.getByRole('checkbox', { name: /교육카드.*1234/ })).toBeChecked()
    expect(screen.getByText('조회된 카드 3장 · 선택 2장')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /이 카드들 선택하기/ }))
    await screen.findByText('배달 정산 파일을 올려주세요')

    expect(connected.map(c => c.token)).toEqual(['opaque', 'opaque-3'])
    expect(new Set(connected.map(c => c.key)).size).toBe(2)
  })

  it('계좌 연결을 마치면 카드를 자동으로 잇지 않고 카드 고르기 단계로 간다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    const posts: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      const path = new URL(url, 'http://x').pathname
      if (init?.method === 'POST') posts.push(path)
      if (url.includes('/bank-accounts')) return Response.json({ accounts: [{ accountId: 'a1', bankName: '한국은행', accountNumberMasked: '0012****5222', accountType: 'CHECKING', balance: 990001, connected: false }] })
      if (url.endsWith('/data-sources') && init?.method === 'POST') return Response.json({ dataSourceId: 'ds_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' })
      if (url.endsWith('/data-sources')) return Response.json({ sources: [] })
      if (url.endsWith('/held-cards')) return Response.json({ cards: [candidate], provenance: 'EDUCATIONAL_PROVIDER' })
      if (path.endsWith('/bank-account-verifications')) return Response.json({ verificationId: 'av_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'PENDING', challengeHint: '거래내역을 확인해 주세요', attemptsRemaining: 5, expiresAt: '2099-01-01T00:00:00Z' })
      if (path.endsWith('/verify')) return Response.json({ verificationId: 'av_01M2DQHG9VVM5YTAMW9M05N2NX', status: 'VERIFIED', usableUntil: '2099-01-01T00:00:00Z' })
      return Response.json({})
    }))
    window.location.hash = 'connect-bank'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(await screen.findByRole('checkbox', { name: /0012\*\*\*\*5222/ }))
    await user.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
    await user.type(await screen.findByLabelText('인증번호'), '1234')
    await user.click(screen.getByRole('button', { name: '확인하고 연결하기' }))

    expect(await screen.findByText('가게에서 쓰는 카드도 골라주세요')).toBeInTheDocument()
    expect(posts.some(p => p.endsWith('/held-card-connections'))).toBe(false)
  })

  it('시드 매장은 [POS 연결]로 POS 매출을 가져오고 끝나면 건수를 알린다', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_1')
    const posted: { path: string; key: string | null }[] = []
    let polls = 0
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      const path = new URL(url, 'http://x').pathname
      if (path.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '싸피식당', role: 'OWNER' }] })
      if (path.endsWith('/demo-seed')) return Response.json({ enabled: true, seedVersion: '2.2.20260925' })
      if (path.endsWith('/demo-seed/pos-import')) { posted.push({ path, key: new Headers(init?.headers).get('Idempotency-Key') }); return Response.json({ jobId: 'job_pos', status: 'QUEUED' }, { status: 202 }) }
      if (path.endsWith('/jobs/job_pos')) return Response.json({ jobId: 'job_pos', type: 'IMPORT', status: ++polls > 1 ? 'SUCCEEDED' : 'RUNNING', processedCount: 1240 })
      return Response.json({})
    }))
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(await screen.findByRole('button', { name: 'POS 연결' }))

    expect(await screen.findByText('POS 연결 완료 · 1,240건', {}, { timeout: 3000 })).toBeInTheDocument()
    expect(posted).toEqual([{ path: '/api/v1/businesses/biz_1/stores/str_1/demo-seed/pos-import', key: expect.stringMatching(/^[0-9a-f-]{36}$/) }])
    expect(screen.queryByRole('button', { name: 'POS 연결' })).not.toBeInTheDocument()
    // CSV 가져오기는 그대로 남는다.
    expect(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' })).toBeInTheDocument()
  })

  it('시드가 아닌 매장에는 [POS 연결]·[카드·배달 정산 불러오기]가 보이지 않는다', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_1')
    const asked: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string) => {
      const path = new URL(url, 'http://x').pathname
      if (path.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '우리 가게', role: 'OWNER' }] })
      if (path.endsWith('/demo-seed')) { asked.push(path); return Response.json({ enabled: false, seedVersion: null }) }
      if (path.endsWith('/held-cards')) return Response.json({ cards: [], provenance: 'TEST_FIXTURE', datasetVersion: 'restaurant-2.2', manifestHash: 'a'.repeat(64) })
      return Response.json({})
    }))
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    expect(await screen.findByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' })).toBeInTheDocument()
    await waitFor(() => expect(asked).toEqual(['/api/v1/businesses/biz_1/stores/str_1/demo-seed']))
    expect(screen.queryByRole('button', { name: 'POS 연결' })).not.toBeInTheDocument()
    window.location.hash = 'connect-card'
    await user.click(await screen.findByRole('button', { name: /카드 없이 넘어가기/ }))
    expect(screen.getByText('배달 정산 파일을 올려주세요')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '카드·배달 정산 불러오기' })).not.toBeInTheDocument()
  })

  it('시드 매장의 정산 불러오기는 접수만 하고, 분석하기가 계좌 수집 뒤 카드 수집 전에 불러온다', async () => {
    useSession.getState().signIn({ accessToken: 'token', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: 'owner' } }, false)
    useSelectedBusiness.getState().select('biz_1')
    const order: string[] = []
    const base = { adapterMode: 'MOCK', seedVersion: '2.2.20260925', status: 'CONNECTED', collectionGaps: [], transactionCount: 0 }
    const sources = [
      { ...base, dataSourceId: 'ds_card', type: 'HELD_CARD', displayName: '카드' },
      { ...base, dataSourceId: 'ds_bank', type: 'BANK_ACCOUNT', displayName: '계좌' },
    ]
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => {
      const path = new URL(url, 'http://x').pathname
      if (path.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '싸피식당', role: 'OWNER' }] })
      if (path.endsWith('/held-cards')) return Response.json({ cards: [], provenance: 'TEST_FIXTURE', datasetVersion: 'restaurant-2.2', manifestHash: 'a'.repeat(64) })
      if (path.endsWith('/demo-seed')) return Response.json({ enabled: true, seedVersion: '2.2.20260925' })
      if (path.endsWith('/demo-seed/settlement-import')) { order.push('settlement'); return Response.json({ jobId: 'job_settle', status: 'QUEUED' }, { status: 202 }) }
      if (path.endsWith('/jobs/job_settle')) return Response.json({ jobId: 'job_settle', type: 'IMPORT', status: 'SUCCEEDED' })
      if (path.endsWith('/data-sources')) return Response.json({ sources })
      const source = sources.find(s => path.endsWith('/data-sources/' + s.dataSourceId))
      if (source) return Response.json({ ...source, recentSyncJobs: [] })
      if (path.endsWith('/sync-jobs') && init?.method === 'POST') {
        const id = JSON.parse(String(init.body)).dataSourceIds[0]
        order.push(id)
        return Response.json({ jobId: 'job_' + id, status: 'QUEUED' })
      }
      const polled = path.match(/\/sync-jobs\/job_(ds_\w+)$/)
      if (polled) return Response.json({ ...status(false, 1), jobId: 'job_' + polled[1], requestedJobId: 'job_' + polled[1], sources: [{ dataSourceId: polled[1], status: 'SUCCEEDED', partial: false, processedCount: 1, retriable: false }] })
      return Response.json({})
    }))
    window.location.hash = 'connect-card'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(await screen.findByRole('button', { name: /카드 없이 넘어가기/ }))
    const request = await screen.findByRole('button', { name: '카드·배달 정산 불러오기' })
    // 서버 연동 버튼이 있는 가게는 버튼 한 번으로 불러오는 흐름으로 안내한다.
    expect(screen.getByText('카드·배달 정산을 불러올게요')).toBeInTheDocument()
    expect(screen.getByText(/한 번이면 카드사·배달앱 정산 내역을 자동으로 가져와요/)).toBeInTheDocument()
    expect(screen.queryByText(/쿠팡이츠 XLSX 지원/)).not.toBeInTheDocument()
    await waitFor(() => expect(request).toBeEnabled())
    await user.click(request)
    // 여기서는 접수만 한다 — 은행 수집 전이라 서버가 받지 않는다.
    expect(order).toEqual([])
    expect(screen.queryByText(/분석하기를 누르면 계좌 거래를 가져온 뒤/)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '정산 불러오기로 계속하기' }))
    expect(screen.getByText('카드·배달 정산 불러오기')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /^분석하기/ }))

    await waitFor(() => expect(order).toEqual(['ds_bank', 'settlement', 'ds_card']), { timeout: 5000 })
  })

  it('카드 건너뜀과 배달 건너뜀을 구별하고 분석 화면 왕복 시 선택을 보존한다', async () => {
    useSelectedBusiness.getState().select('biz_1')
    vi.stubGlobal('fetch', vi.fn(async (url: string) => url.endsWith('/held-cards') ? Response.json({ cards: [], provenance: 'EDUCATIONAL_PROVIDER' }) : Response.json({})))
    window.location.hash = 'connect-card'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    expect(await screen.findByText(/조회된 카드가 없어요/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /신한카드/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /카드 없이 넘어가기/ }))
    await user.click(screen.getByRole('button', { name: /배달 정산 없이 넘어가기/ }))
    expect(screen.getByText('연결할 항목을 확인해 주세요')).toBeInTheDocument()
    const skipped = screen.getAllByText('건너뜀')
    expect(skipped.length).toBeGreaterThanOrEqual(2)
    expect(screen.queryByText('연결이 모두 끝났어요')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /^분석하기/ }))
    expect(
      screen.getByRole('heading', { name: '저장된 가게 자료를 분석할 준비를 해요' }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '연결 화면으로 가기' }))
    expect(screen.getByText('카드 연결 안 함')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '연결 대상 수정' }))
    expect(screen.getByText('토스 POS를 연결해 주세요')).toBeInTheDocument()
  })

  it('실제 파일에서 읽지 않은 건수·기간·금액을 만들어 표시하지 않는다', async () => {
    window.location.hash = 'connect-delivery'
    const user = userEvent.setup()
    const { container } = render(<PrototypeV7App />)
    const input = container.querySelector<HTMLInputElement>('input[type=file]')!
    await user.upload(input, new File(['date,amount'], '정산.csv', { type: 'text/csv' }))
    expect(await screen.findByText('정산.csv')).toBeInTheDocument()
    expect(screen.getByText('현재 쿠팡이츠 XLSX 양식만 저장할 수 있어요. 이 파일은 지원하지 않아요.')).toBeInTheDocument()
    expect(screen.queryByText(/정산 48건|3,180,000/)).not.toBeInTheDocument()
  })

  it('기존 POS 패널 안에서 표준 CSV fallback을 제공하고 외부 연결이나 분석 준비로 표시하지 않는다', async () => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    const input = screen.getByLabelText('POS 표준 CSV 파일 선택')
    await user.upload(input, new File(['salesDate,amount'], 'pos.csv', { type: 'text/csv' }))
    expect(await screen.findByText('pos.csv')).toBeInTheDocument()
    expect(screen.getByText(/POS 표준 CSV만 지원/)).toBeInTheDocument()
    expect(screen.getAllByText(/외부 POS 연결과 현금흐름 분석 완료를 뜻하지 않아요/).length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText(/필수 열: 영업일자·결제수단·총매출금액·주문건수/)).toBeInTheDocument()
    expect(screen.getByText(/상품별 내역은 제공하지 않아요/)).toBeInTheDocument()
    expect(screen.queryByText(/POS 연결 완료|분석 준비 완료/)).not.toBeInTheDocument()
    // 모달은 body 로 나간다 — 컨테이너가 아니라 문서에서 찾는다.
    expect(document.querySelector("input[accept=\".csv\"]")).toBe(input)
  })
  it('can close and reopen the POS modal without losing a selected file', async () => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    await user.upload(screen.getByLabelText('POS 표준 CSV 파일 선택'), new File(['rows'], 'qa.csv', { type: 'text/csv' }))
    // 경고가 더는 모달로 겹치지 않으므로 '닫기'는 POS 모달 것 하나뿐이다 (480 의 우회 제거).
    await user.click(screen.getByRole('button', { name: '닫기' }))
    expect(screen.queryByRole('heading', { name: 'POS 표준 CSV 파일로 가져오기' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    expect(screen.getByText('qa.csv')).toBeInTheDocument()
  })

  /*
    POS 단계는 한 칸이다. 확인할 것은 "고른 매장을 연결된 것처럼 보여주지 않는다" 와
    "이 버튼은 저장이 아니라 계좌 단계로 넘어간다" 두 가지다.
  */
  it('does not present the sample merchant as connected, and the step button only moves on', async () => {
    window.location.hash = 'connect'
    render(<PrototypeV7App />)
    expect(screen.queryByText('망원동 커피클럽')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '이 매장으로 시작하기' })).not.toBeInTheDocument()
    expect(screen.queryByText('연결된 매장을 확인해주세요')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '계좌 연결로 계속하기' }))
    expect(screen.getByText('계좌와 카드를 한 번에 불러올게요')).toBeInTheDocument()
    expect(screen.queryByText(/망원동 커피클럽/)).not.toBeInTheDocument()
  })

  it('POS 단계는 한 칸이고 테스트 자료 선언 입력을 요구하지 않는다', async () => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    const posGroup = screen.getByText('POS 연결').parentElement!
    expect(within(posGroup).getByText('0/1')).toBeInTheDocument()
    expect(screen.queryByText('카드 단말기')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    expect(screen.queryByRole('checkbox', { name: /생성한 테스트 자료/ })).not.toBeInTheDocument()
    expect(screen.queryByText(/64자리 소문자 SHA-256/)).not.toBeInTheDocument()
    expect(screen.queryByLabelText('자료 버전')).not.toBeInTheDocument()
  })

  /*
    막힌 이유를 모달 위에 모달로 세우면 뒤엣것이 가려지고 닫기가 두 개가 된다.
    모달 안에서는 같은 문구가 경고 줄로 남아 있어야 저장 버튼이 왜 회색인지 읽힌다.
  */
  it('모달 안에서는 저장 불가 사유를 모달로 겹치지 않고 그 자리에 세운다', async () => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    expect(screen.getAllByRole('button', { name: '닫기' })).toHaveLength(1)
    expect(screen.queryByRole('heading', { name: '아직 파일을 저장할 수 없어요' })).not.toBeInTheDocument()
    expect(await screen.findByRole('alert')).toHaveTextContent(/로그인|매장/)
    expect(screen.getByRole('button', { name: '매장 다시 확인' })).toBeInTheDocument()
  })

  it('고른 파일은 점선 상자 안에 들어가고 바꾸기·삭제로 고칠 수 있다', async () => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    const input = screen.getByLabelText('POS 표준 CSV 파일 선택')
    await user.upload(input, new File(['rows'], 'pos.csv', { type: 'text/csv' }))
    const row = await screen.findByText('pos.csv')
    // 안내 문구와 같은 상자에 들어 있어야 한다 — 상자 밖 별도 목록이 아니다.
    const box = screen.getByText('POS 표준 CSV만 지원 · UTF-8 · 최대 20 MiB').closest('div')!.parentElement!
    expect(box).toContainElement(row)
    expect(screen.getByRole('button', { name: 'pos.csv 파일 바꾸기' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'pos.csv 삭제' }))
    expect(screen.queryByText('pos.csv')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '올린 파일 저장하기' })).not.toBeInTheDocument()
  })

  it('저장 전 검증에서 알 수 없는 열과 중복 후보를 실제 행에 보여준다', async () => {
    useSession.getState().signIn({ accessToken: 'test-token', refreshToken: 'test-refresh', user: { userId: 'usr_real', email: null, nickname: 'test' } }, false)
    useSelectedBusiness.getState().select('biz_real')
    const requests: string[] = []
    vi.stubGlobal('fetch', vi.fn(async (path: string) => {
      requests.push(path)
      if (path.endsWith('/businesses')) return Response.json({ content: [{ businessId: 'biz_real', primaryStoreId: 'str_real', name: '우리 가게', role: 'OWNER' }] })
      if (path.endsWith('/validate')) return Response.json({
        validationId: 'val_review', importType: 'POS_STANDARD', fileName: 'pos.csv', totalRows: 2, validRows: 2, errorRows: 0,
        columnCheck: { missingColumns: [], unknownColumns: ['memo', 'manager'] }, errors: [],
        duplicateCheck: { duplicatedRows: 1, crossFileIdentityVerified: false }, expiresAt: '2099-01-01T00:00:00Z',
      })
      throw new Error(path)
    }))
    window.location.hash = 'connect'
    const user = userEvent.setup()
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: 'POS 표준 CSV 파일로 가져오기' }))
    await user.upload(screen.getByLabelText('POS 표준 CSV 파일 선택'), new File(['rows'], 'pos.csv', { type: 'text/csv' }))
    const submit = screen.getByRole('button', { name: /올린 파일 저장하기/ })
    await waitFor(() => expect(submit).toBeEnabled())
    await user.click(submit)
    expect(await screen.findByText('알 수 없는 열: memo · manager')).toBeInTheDocument()
    expect(screen.getByText('정상 2행에는 중복 후보 1행이 포함돼요. 저장할 때 제외될 수 있어요.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '안내 확인 후 저장' })).toBeInTheDocument()
    expect(requests.some(path => path.endsWith('/imports'))).toBe(false)
  })

  it.each([true, false])('코드 복사 성공 여부를 정직하게 안내한다: %s', async (success) => {
    window.location.hash = 'connect'
    const user = userEvent.setup()
    vi.spyOn(navigator.clipboard, 'writeText').mockImplementation(async () => {
      if (!success) throw new Error('blocked')
    })
    render(<PrototypeV7App />)
    await user.click(screen.getByRole('button', { name: '코드 복사' }))
    expect(screen.queryByText(/이 코드를 넣으면 연결이 끝나요|위 코드 넣으면 연결 완료/)).not.toBeInTheDocument()
    expect(
      await screen.findByText(
        success
          ? '서비스 코드를 복사했어요.'
          : '복사하지 못했어요. 코드를 직접 선택해 복사해 주세요.',
      ),
    ).toBeInTheDocument()
  })
})

it('파일을 저장할 수 없는 상태는 회색 한 줄이 아니라 경고 모달로 세운다', async () => {
  window.location.hash = 'connect-delivery'
  const user = userEvent.setup()
  render(<PrototypeV7App />)

  expect(await screen.findByRole('heading', { name: '아직 파일을 저장할 수 없어요' })).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent(/매장/)
  expect(screen.getByRole('button', { name: '매장 다시 확인' })).toBeEnabled()

  // 닫으면 같은 문구로는 다시 세우지 않는다.
  await user.click(screen.getByRole('button', { name: '닫기' }))
  expect(screen.queryByRole('heading', { name: '아직 파일을 저장할 수 없어요' })).not.toBeInTheDocument()
})
