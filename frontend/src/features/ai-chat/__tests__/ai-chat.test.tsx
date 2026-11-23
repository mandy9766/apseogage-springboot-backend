import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import '@/entities/prototype-data'
import '@/pages'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import { takeChatHandoff } from '@/features/scenario-draft/chatHandoff'
import { externalEvidence, sourceLink } from '../PrototypeAiChat'

let client: QueryClient
const retentionNotice = '대화는 저장하지 않아요. 새로고침하거나 로그아웃·가게를 바꾸면 사라져요.'
const context = {
  retention: 'SESSION_ONLY',
  retentionNotice: '대화는 이 화면을 벗어나면 사라집니다.',
  basis: { twinVersion: 17, asOf: '2026-09-16T09:00:00+09:00', stale: false },
  capabilities: [
    {
      code: 'STORE_FINANCIAL_READ',
      sourceType: 'STORE',
      status: 'AVAILABLE',
      asOf: '2026-09-16T09:00:00+09:00',
    },
  ],
  suggestedQuestions: ['최근 3개월 순현금흐름은 어때?'],
  externalSourcesAvailable: true,
  // AI-14 가 골라 준 기준 계획. 화면은 이 값을 지목하지 않고 받기만 한다 (451).
  scenario: { scenarioId: 'scn_winter', name: '겨울 확장 계획' },
}
const answer = {
  answer: '조회한 순현금흐름입니다.',
  answerStatus: 'VERIFIED',
  metrics: [
    {
      code: 'CASH_FLOW',
      label: '확정 순현금흐름',
      value: 1234567,
      unit: 'KRW',
      period: { from: '2026-08-01', to: '2026-08-31' },
      sourceIds: ['src_1'],
      cited: true,
    },
  ],
  sources: [
    {
      sourceId: 'src_1',
      type: 'STORE',
      label: '내 가게 금융 데이터',
      reference: { resourceType: 'FINANCIAL_TWIN', version: 17 },
    },
  ],
  basis: { twinVersion: 17 },
  warnings: [],
  limitations: ['확정 거래만 포함합니다.'],
  followUpQuestions: ['비용을 알려줘'],
  elapsedMs: 340,
}
type Handler = (path: string, init?: RequestInit) => Response | Promise<Response>
function setup(handler?: Handler, withStore = true) {
  const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = String(input)
    if (path === '/api/v1/businesses')
      return Response.json({
        content: [
          {
            businessId: 'biz_a',
            primaryStoreId: withStore ? 'str_a' : null,
            name: 'A',
            role: 'OWNER',
          },
          { businessId: 'biz_b', primaryStoreId: 'str_b', name: 'B', role: 'OWNER' },
        ],
      })
    if (handler) return handler(path, init)
    return Response.json(path.endsWith('/context') ? context : answer)
  })
  vi.stubGlobal('fetch', fetcher)
  const rendered = render(
    <QueryClientProvider client={client}>
      <prototypeWindow.AiChat />
    </QueryClientProvider>,
  )
  return { fetcher, ...rendered }
}
function signIn(id = 'usr_a') {
  useSession.getState().signIn(
    {
      accessToken: 'chat-access',
      refreshToken: 'chat-refresh',
      user: { userId: id, nickname: '사장님', email: null },
    },
    false,
  )
}
async function ask(text = '이번 달 실제 현금흐름') {
  await screen.findByText(context.suggestedQuestions[0]!)
  fireEvent.change(screen.getByRole('textbox'), { target: { value: text } })
  fireEvent.click(screen.getByRole('button', { name: '물어보기' }))
}
beforeEach(() => {
  client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  signIn()
  useSelectedBusiness.getState().select('biz_a')
})
afterEach(() => {
  cleanup()
  client.clear()
  useSession.getState().clear()
  window.localStorage.clear()
  window.sessionStorage.clear()
  vi.unstubAllGlobals()
  takeChatHandoff()
})

it('gets a real scoped basis then posts through the authenticated public client and renders API evidence', async () => {
  const { fetcher } = setup()
  await ask()
  expect(await screen.findByText(answer.answer)).toBeInTheDocument()
  expect(screen.queryByText(/근거: 내 가게 데이터/)).not.toBeInTheDocument()
  // 대화는 떠다니는 패널이 들고 있어 화면을 옮겨도 남는다. 서버의 "이 화면을 벗어나면" 안내 대신 실제 수명을 적는다.
  expect(screen.getByText(retentionNotice)).toBeInTheDocument()
  expect(screen.queryByText(context.retentionNotice)).not.toBeInTheDocument()
  expect(screen.getByText('1,234,567원')).toBeInTheDocument()
  expect(screen.getByText(answer.limitations[0]!)).toBeInTheDocument()
  expect(screen.getAllByText('내 가게 금융 데이터').length).toBeGreaterThan(0)
  const post = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(post[0]).toBe('/api/v1/businesses/biz_a/stores/str_a/ai/questions')
  expect(new Headers(post[1]?.headers).get('Authorization')).toBe('Bearer chat-access')
  expect(JSON.parse(String(post[1]?.body))).toEqual({
    content: '이번 달 실제 현금흐름',
    // 계획은 AI-14 가 고른 것을 그대로 돌려보낸다. 화면이 다시 고르지 않는다 (451).
    scenarioId: 'scn_winter',
    expectedBasis: { twinVersion: 17, scenarioVersion: null },
    // 체크박스가 아니라 서버가 알려 준 가용 여부다. 기본 꺼짐이던 시절
    // "동네 평균보다 높아?" 가 빈손으로 답했다.
    allowExternalSources: true,
    history: [],
  })
  expect(screen.queryByRole('checkbox', { name: /외부 상권/ })).toBeNull()
  // 어느 계획을 기준으로 답했는지 보여야 한다 — 자동 선택을 허용하는 조건이다.
  expect(screen.getAllByText(/겨울 확장 계획/).length).toBeGreaterThan(0)
  expect(screen.queryByText('오후 3:26')).not.toBeInTheDocument()
  expect(fetcher.mock.calls.every(([path]) => String(path).startsWith('/api/v1/'))).toBe(true)
})

it('keeps a business from the second list page as the chat request scope', async () => {
  useSelectedBusiness.getState().select('biz_b')
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const path = String(input)
      if (path === '/api/v1/businesses')
        return Response.json({
          content: [{ businessId: 'biz_a', primaryStoreId: 'str_a', name: 'A', role: 'OWNER' }],
          page: { number: 0, hasNext: true },
        })
      if (path === '/api/v1/businesses?page=1&size=20')
        return Response.json({
          content: [{ businessId: 'biz_b', primaryStoreId: 'str_b', name: 'B', role: 'OWNER' }],
          page: { number: 1, hasNext: false },
        })
      if (path.includes('/businesses/biz_b/stores/str_b/'))
        return Response.json(path.endsWith('/context') ? context : answer)
      return Response.json({ code: 'RESOURCE_NOT_FOUND' }, { status: 404 })
    }),
  )
  render(
    <QueryClientProvider client={client}>
      <prototypeWindow.AiChat />
    </QueryClientProvider>,
  )
  await ask()
  expect(await screen.findByText(answer.answer)).toBeVisible()
  expect(useSelectedBusiness.getState().businessId).toBe('biz_b')
})

it('keeps send disabled on missing Twin and retries context without manufacturing a version', async () => {
  let ready = false
  const { fetcher } = setup(() =>
    Response.json(
      ready ? context : { code: 'TWIN_NOT_READY', message: '확정 데이터가 없습니다.' },
      { status: ready ? 200 : 409 },
    ),
  )
  await screen.findByRole('button', { name: '가게 자료 다시 확인' })
  expect(screen.queryByText(/확정된 가게 데이터/)).not.toBeInTheDocument()
  expect(screen.queryByText(/근거: 내 가게 데이터/)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '물어보기' })).toBeDisabled()
  fireEvent.change(screen.getByRole('textbox'), { target: { value: '순현금흐름을 알려줘' } })
  ready = true
  fireEvent.click(screen.getByRole('button', { name: '가게 자료 다시 확인' }))
  await screen.findByText(context.suggestedQuestions[0]!)
  expect(screen.getByRole('button', { name: '물어보기' })).toBeEnabled()
  expect(screen.getByRole('textbox')).toHaveValue('순현금흐름을 알려줘')
  expect(fetcher.mock.calls.some(([path]) => String(path).endsWith('/questions'))).toBe(false)
})

it.each(['UNAVAILABLE', 'DISCARDED'])(
  'never displays unverified prose for %s and preserves real metrics',
  async (status) => {
    setup((path) =>
      Response.json(
        path.endsWith('/context')
          ? context
          : {
              ...answer,
              answer: '표시하면 안 되는 답변',
              answerStatus: status,
              notice: '현재 AI 설명을 표시할 수 없습니다.',
              warnings: [
                { code: 'DATA_STALE', capabilityCode: 'STORE_FINANCIAL_READ', retryable: false },
              ],
            },
      ),
    )
    await ask()
    expect(await screen.findByText('현재 AI 설명을 표시할 수 없습니다.')).toBeInTheDocument()
    expect(screen.queryByText('표시하면 안 되는 답변')).not.toBeInTheDocument()
    expect(screen.getByText('1,234,567원')).toBeInTheDocument()
    expect(screen.getByText(/오래된 자료/)).toBeInTheDocument()
  },
)

it('clears conversation locally and suppresses a late response even if transport ignores abort', async () => {
  let resolve!: (value: Response) => void
  const { fetcher } = setup((path) =>
    path.endsWith('/context')
      ? Response.json(context)
      : new Promise<Response>((r) => {
          resolve = r
        }),
  )
  await ask()
  fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Enter' })
  expect(fetcher.mock.calls.filter(([path]) => String(path).endsWith('/questions'))).toHaveLength(1)
  fireEvent.click(screen.getByRole('button', { name: '대화 지우기' }))
  const pending = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(pending[1]?.signal?.aborted).toBe(true)
  const count = fetcher.mock.calls.length
  await act(async () => resolve(Response.json(answer)))
  expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
  expect(screen.queryByText('이번 달 실제 현금흐름')).not.toBeInTheDocument()
  expect(fetcher.mock.calls.length).toBe(count)
})

it.each(['business', 'user', 'logout'])(
  'does not reveal an old question after %s scope changes',
  async (change) => {
    let resolve!: (value: Response) => void
    const { fetcher } = setup((path) =>
      path.endsWith('/context')
        ? Response.json(context)
        : new Promise<Response>((r) => {
            resolve = r
          }),
    )
    await ask('이전 가게 질문')
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '작성 중인 질문' } })
    act(() => {
      if (change === 'business') useSelectedBusiness.getState().select('biz_b')
      else if (change === 'user') signIn('usr_b')
      else useSession.getState().clear()
    })
    await act(async () => resolve(Response.json(answer)))
    expect(screen.queryByText('이전 가게 질문')).not.toBeInTheDocument()
    expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
    expect(screen.getByRole('textbox')).toHaveValue('')
    if (change === 'business')
      await waitFor(() =>
        expect(
          fetcher.mock.calls.some(
            ([path]) => String(path) === '/api/v1/businesses/biz_b/stores/str_b/ai/context',
          ),
        ).toBe(true),
      )
  },
)

it('refreshes a conflicting basis and only resends when explicitly retried', async () => {
  let version = 17
  let posts = 0
  const { fetcher } = setup((path) => {
    if (path.endsWith('/context'))
      return Response.json({ ...context, basis: { ...context.basis, twinVersion: version } })
    posts++
    if (posts === 1) {
      version = 18
      return Response.json(
        { code: 'VERSION_CONFLICT', message: '기준이 바뀌었습니다.' },
        { status: 409 },
      )
    }
    return Response.json({ ...answer, basis: { twinVersion: 18 } })
  })
  await ask()
  expect(await screen.findByRole('alert')).toHaveTextContent(/기준/)
  await waitFor(() =>
    expect(fetcher.mock.calls.filter(([path]) => String(path).endsWith('/context')).length).toBe(2),
  )
  expect(posts).toBe(1)
  fireEvent.click(screen.getByRole('button', { name: '질문 다시 보내기' }))
  await screen.findByText(answer.answer)
  const last = fetcher.mock.calls.filter(([path]) => String(path).endsWith('/questions')).at(-1)!
  expect(JSON.parse(String(last[1]?.body)).expectedBasis.twinVersion).toBe(18)
  expect(screen.getAllByText('이번 달 실제 현금흐름')).toHaveLength(1)
})

it('caps client history and input without saving conversations in browser storage', async () => {
  const { fetcher } = setup()
  for (let i = 0; i < 7; i++) {
    await ask(`질문 ${i}: ${'가'.repeat(600)}`)
    await waitFor(() => expect(screen.getAllByText(answer.answer)).toHaveLength(i + 1))
  }
  const posts = fetcher.mock.calls.filter(([path]) => String(path).endsWith('/questions'))
  const body = JSON.parse(String(posts.at(-1)![1]?.body))
  expect(body.history.length).toBeLessThanOrEqual(10)
  expect(
    body.history.reduce((sum: number, turn: { content: string }) => sum + turn.content.length, 0),
  ).toBeLessThanOrEqual(4000)
  expect(
    body.history.every((turn: { role: string }) => ['USER', 'ASSISTANT'].includes(turn.role)),
  ).toBe(true)
  fireEvent.change(screen.getByRole('textbox'), { target: { value: '가'.repeat(1001) } })
  expect(screen.getByRole('button', { name: '물어보기' })).toBeDisabled()
  expect(within(screen.getByRole('textbox').parentElement!).getByText(/1,000/)).toBeInTheDocument()
  expect(JSON.stringify(window.localStorage)).not.toContain('질문 0')
  expect(JSON.stringify(window.sessionStorage)).not.toContain('질문 0')
})

it.each([
  [429, 'AI_RATE_LIMITED'],
  [503, 'AI_UNAVAILABLE'],
])('keeps HTTP %s failure honest and retries only on click', async (status, code) => {
  let available = false
  const { fetcher } = setup((path) =>
    path.endsWith('/context')
      ? Response.json(context)
      : available
        ? Response.json(answer)
        : Response.json({ code, message: 'AI 실패' }, { status: Number(status) }),
  )
  await ask()
  expect(await screen.findByRole('alert')).toHaveTextContent(/잠시 후/)
  expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
  expect(fetcher.mock.calls.filter(([path]) => String(path).endsWith('/questions'))).toHaveLength(1)
  available = true
  fireEvent.click(screen.getByRole('button', { name: '질문 다시 보내기' }))
  await screen.findByText(answer.answer)
})

it('aborts pending work when leaving the screen and never restores the old conversation', async () => {
  let resolve!: (value: Response) => void
  const { fetcher, unmount } = setup((path) =>
    path.endsWith('/context')
      ? Response.json(context)
      : new Promise<Response>((r) => {
          resolve = r
        }),
  )
  await ask('화면 이탈 전 질문')
  unmount()
  const pending = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(pending[1]?.signal?.aborted).toBe(true)
  await act(async () => resolve(Response.json(answer)))
  setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  expect(screen.queryByText('화면 이탈 전 질문')).not.toBeInTheDocument()
  expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
})

it.each([
  ['2026-09-26T12:00:00+09:00', '8월 매출은 얼마야?', '8월 재료비 비중은 어때?'],
  ['2027-01-05T12:00:00+09:00', '2026년 8월 매출은 얼마야?', '2026년 8월 재료비 비중은 어때?'],
])('keeps plan suggestions out of the sales category and says the month in words (today %s)', async (today, sales, material) => {
  // 서버 추천 질문의 "2026-08" 은 화면과 보내는 질문 모두 "8월"(다른 해면 "2026년 8월")로 바뀐다.
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(today))
  try {
    const { fetcher } = setup((path) =>
      Response.json(
        path.endsWith('/context')
          ? {
              ...context,
              suggestedQuestions: [
                '「겨울 확장 계획」에서 가장 위험한 달은 언제야?',
                '2026-08 매출은 얼마야?',
                '2026-08 재료비 비중은 어때?',
              ],
            }
          : answer,
      ),
    )
    const tile = await screen.findByRole('button', { name: /매출과 남는 돈/ })
    await waitFor(() => expect(tile).toHaveTextContent(sales))
    expect(screen.getByRole('button', { name: /지출 구조/ })).toHaveTextContent(material)
    expect(screen.queryByText(/2026-08/)).not.toBeInTheDocument()
    fireEvent.click(tile)
    await screen.findByText(answer.answer)
    const request = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
    expect(JSON.parse(String(request[1]?.body)).content).toBe(sales)
  } finally {
    vi.useRealTimers()
  }
})

it('sends a settlement question without a server suggestion', async () => {
  const { fetcher } = setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  fireEvent.click(screen.getByRole('button', { name: /정산과 입금/ }))
  await screen.findByText(answer.answer)
  const post = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(JSON.parse(String(post[1]?.body)).content).toBe(
    '확인할 수 있는 정산과 입금 내역을 알려줘.',
  )
})

// ── 첫 화면 추천·기준 문구 (Spec 2026-09-26-chat-demo-polish-2 6·7) ──

it('offers the three what-if questions once the store data is ready and sends the one tapped', async () => {
  const { fetcher } = setup()
  const group = await screen.findByRole('group', { name: '미리 계산해 보기' })
  const buttons = within(group).getAllByRole('button')
  expect(buttons.map((b) => b.textContent)).toEqual([
    '12월부터 월 120만원으로 알바 한 명 뽑으면?',
    '인테리어 500만원, 언제 하는 게 제일 좋아?',
    '매달 얼마까지 더 써도 괜찮아?',
  ])
  // 기존 네 주제는 그대로다.
  for (const title of ['매출과 남는 돈', '지출 구조', '정산과 입금', '내가 세운 계획']) {
    expect(screen.getByRole('button', { name: new RegExp(title) })).toBeInTheDocument()
  }
  fireEvent.click(buttons[1]!)
  await screen.findByText(answer.answer)
  const post = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(JSON.parse(String(post[1]?.body)).content).toBe('인테리어 500만원, 언제 하는 게 제일 좋아?')
})

it('hides the what-if questions while the store data is not ready', async () => {
  setup(() => Response.json({ ...context, basis: { ...context.basis, twinVersion: 0 } }))
  await screen.findByRole('button', { name: '가게 자료 다시 확인' })
  expect(screen.queryByRole('group', { name: '미리 계산해 보기' })).toBeNull()
})

it('states the analysis time without a stale warning and keeps staleness in the evidence details', async () => {
  const stale = { ...context, basis: { ...context.basis, stale: true } }
  setup((path) => Response.json(path.endsWith('/context') ? stale : answer))
  expect(await screen.findByText('9월 16일 오전 9:00 분석 기준')).toBeInTheDocument()
  await ask()
  await screen.findByText(answer.answer)
  expect(screen.queryByText(/오래된 기준|오래된 계획/)).toBeNull()
  expect(screen.getByText(/질문 기준 · .* · 계획 「겨울 확장 계획」$/)).toBeInTheDocument()
  const details = screen.getByText('근거와 출처 확인').closest('details')!
  expect(
    within(details).getByText('최근 자료가 아직 반영되지 않은 기준일 수 있어요.'),
  ).toBeInTheDocument()
})

// ── 추천 질문 한 화면 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 1) ──

it('shows store, what-if and area suggestions together without tabs', async () => {
  setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  expect(screen.queryByRole('button', { name: /내 가게 데이터|우리 동네 상권/ })).toBeNull()
  expect(screen.queryByRole('button', { pressed: true })).toBeNull()
  const store = screen.getByRole('group', { name: '내 가게' })
  for (const title of ['매출과 남는 돈', '지출 구조', '정산과 입금', '내가 세운 계획']) {
    expect(within(store).getByRole('button', { name: new RegExp(title) })).toBeInTheDocument()
  }
  expect(within(screen.getByRole('group', { name: '미리 계산해 보기' })).getAllByRole('button')).toHaveLength(3)
  // 서버 추천에 상권 질문이 없으면 순위·추세·2호점. 구·업종 이름을 모르므로 지어내지 않는다.
  const area = screen.getByRole('group', { name: '우리 동네' })
  expect(within(area).getAllByRole('button').map((b) => b.textContent)).toEqual([
    '같은 구에서 우리 동네는 몇 등이야?',
    '동네 같은 업종 시장이랑 우리 가게 추세 비교해줘',
    '2호점 내면 어디가 좋아?',
  ])
  expect(area).not.toHaveTextContent(/강남구|한식/)
})

it.each([
  '같은 구에서 우리 동네는 몇 등이야?',
  '동네 같은 업종 시장이랑 우리 가게 추세 비교해줘',
  '2호점 내면 어디가 좋아?',
])('sends the area question %s with external sources allowed', async (question) => {
  const { fetcher } = setup()
  const area = await screen.findByRole('group', { name: '우리 동네' })
  for (const unsupported of ['경쟁 현황', '배달과 온라인', '유동인구와 행사']) {
    expect(screen.queryByText(unsupported)).not.toBeInTheDocument()
  }
  fireEvent.click(within(area).getByRole('button', { name: question }))
  await screen.findByText(answer.answer)
  const post = fetcher.mock.calls.find(([path]) => String(path).endsWith('/questions'))!
  expect(JSON.parse(String(post[1]?.body))).toMatchObject({
    content: question,
    allowExternalSources: true,
  })
})

it('puts the server area suggestions first and fills only the topics it did not cover', async () => {
  const withArea = {
    ...context,
    suggestedQuestions: [...context.suggestedQuestions, '우리 동네는 같은 구에서 몇 등이야?'],
  }
  setup((path) => Response.json(path.endsWith('/context') ? withArea : answer))
  const area = await screen.findByRole('group', { name: '우리 동네' })
  // 서버가 순위를 줬으니 고정 순위 질문은 더하지 않고, 추세·2호점만 채운다.
  expect(within(area).getAllByRole('button').map((b) => b.textContent)).toEqual([
    '우리 동네는 같은 구에서 몇 등이야?',
    '동네 같은 업종 시장이랑 우리 가게 추세 비교해줘',
    '2호점 내면 어디가 좋아?',
  ])
})

it('puts the unavailable notice in the area group instead of questions and sends nothing', async () => {
  const { fetcher } = setup(() => Response.json({ ...context, externalSourcesAvailable: false }))
  const area = await screen.findByRole('group', { name: '우리 동네' })
  expect(within(area).queryAllByRole('button')).toHaveLength(0)
  expect(area).toHaveTextContent('우리 동네 상권 자료를 지금은 쓸 수 없어 내 가게 자료로만 답합니다.')
  // 다른 두 칸은 그대로다.
  expect(within(screen.getByRole('group', { name: '미리 계산해 보기' })).getAllByRole('button')).toHaveLength(3)
  expect(fetcher.mock.calls.some(([path]) => String(path).endsWith('/questions'))).toBe(false)
})

it('says the area data is being prepared when the server reports no stats for this business', async () => {
  const { fetcher } = setup((path) =>
    Response.json(
      path.endsWith('/context')
        ? {
            ...context,
            externalSourcesAvailable: false,
            capabilities: [
              ...context.capabilities,
              {
                code: 'COMMERCIAL_AREA_READ',
                sourceType: 'EXTERNAL',
                status: 'UNAVAILABLE',
                reasonCode: 'NO_DATA_AVAILABLE',
                asOf: null,
              },
            ],
          }
        : answer,
    ),
  )
  const area = await screen.findByRole('group', { name: '우리 동네' })
  expect(area).toHaveTextContent('상권 자료 준비 중이에요')
  expect(within(area).queryAllByRole('button')).toHaveLength(0)
  expect(fetcher.mock.calls.some(([path]) => String(path).endsWith('/questions'))).toBe(false)
})

it('links a plan-result answer to its result screen and shows the verdict as words', async () => {
  setup((path) =>
    Response.json(
      path.endsWith('/context')
        ? context
        : {
            ...answer,
            metrics: [
              {
                code: 'PLAN_RISK_VERDICT',
                label: '계획 위험 판정: 최소 유지 잔액 미달',
                value: 1,
                unit: 'COUNT',
                period: { from: '2026-10-01', to: '2027-09-30' },
                sourceIds: ['src_1'],
                cited: false,
              },
            ],
            sources: [
              {
                sourceId: 'src_1',
                type: 'PLAN',
                label: '계획 계산 결과',
                reference: {
                  resourceType: 'SIMULATION_RESULT',
                  referenceId: 'res_01JAV8',
                  version: 5,
                },
              },
            ],
            links: [{ type: 'RESULT', resultId: 'res_01JAV8', label: '결과 자세히 보기' }],
          },
    ),
  )
  await ask('계획대로 가면 안전해?')
  const link = await screen.findByRole('link', { name: /결과 자세히 보기/ })
  expect(link).toHaveAttribute('href', '/scenarios/result?resultId=res_01JAV8')
  // 판정은 순서 번호(1개)가 아니라 단어로 보인다.
  expect(screen.getByText('최소 유지 잔액 미달')).toBeInTheDocument()
  expect(screen.queryByText('1개')).not.toBeInTheDocument()
  // 누르면 새로고침 없이 결과 화면으로 간다 — 대화가 남는다.
  const click = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 })
  link.dispatchEvent(click)
  expect(click.defaultPrevented).toBe(true)
  expect(new URLSearchParams(window.location.search).get('resultId')).toBe('res_01JAV8')
  expect(window.location.hash).toBe('#sim-result')
  expect(screen.getByText('계획대로 가면 안전해?')).toBeInTheDocument()
  window.history.replaceState(null, '', '/')
})

it('adds no result link when the answer has none', async () => {
  setup()
  await ask()
  await screen.findByText(answer.answer)
  expect(screen.queryByRole('link', { name: /결과 자세히 보기/ })).toBeNull()
})

it('keeps successive answers in a scrollable transcript above the composer with one retention notice', async () => {
  let index = 0
  setup((path) =>
    Response.json(path.endsWith('/context') ? context : { ...answer, answer: '답변 ' + ++index }),
  )
  await ask('첫 질문')
  await screen.findByText('답변 1')
  await ask('다음 질문')
  await screen.findByText('답변 2')
  const log = screen.getByRole('log', { name: 'AI 대화' })
  expect(log.textContent).toMatch(/첫 질문[\s\S]*답변 1[\s\S]*다음 질문[\s\S]*답변 2/)
  expect(log.style.maxHeight).toBe('')
  expect(log.style.overflowY).toBe('auto')
  expect(screen.getAllByText(retentionNotice)).toHaveLength(1)
  expect(screen.queryByText(/AI에게는 계좌번호 없이 요약만 전달해요/)).not.toBeInTheDocument()
  const question = screen.getByText('첫 질문').parentElement!.parentElement!
  expect(question).toHaveStyle({ justifyContent: 'flex-end', flexShrink: '0' })
})

it('explains unsupported questions without claiming a transaction was requested', async () => {
  setup((path) =>
    path.endsWith('/context')
      ? Response.json(context)
      : Response.json({ code: 'QUESTION_OUT_OF_SCOPE', message: '지원 범위 밖' }, { status: 422 }),
  )
  await ask('엽떡 레시피 알려줘')
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('가게 매출·비용, 저장한 계획, 조회 가능한 상권 자료')
  expect(alert).not.toHaveTextContent('거래 실행이나 계획 변경')
  expect(screen.queryByRole('button', { name: '질문 다시 보내기' })).not.toBeInTheDocument()
})

it('does not submit during Korean IME composition', async () => {
  const { fetcher } = setup()
  await screen.findByText(context.suggestedQuestions[0]!)
  fireEvent.change(screen.getByRole('textbox'), { target: { value: '조합 중' } })
  fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Enter', isComposing: true })
  expect(fetcher.mock.calls.some(([path]) => String(path).endsWith('/questions'))).toBe(false)
})

it('never invents a store id when the selected business has no primary store', async () => {
  const { fetcher } = setup(undefined, false)
  await waitFor(() =>
    expect(screen.getByRole('textbox')).toHaveAttribute(
      'title',
      '선택한 가게에 등록된 대표 매장이 없습니다.',
    ),
  )
  expect(screen.getByRole('button', { name: '물어보기' })).toBeDisabled()
  expect(fetcher.mock.calls.every(([path]) => String(path) === '/api/v1/businesses')).toBe(true)
})

it('does not call protected APIs without an authenticated session', () => {
  useSession.getState().clear()
  const { fetcher } = setup()
  expect(screen.getByRole('textbox')).toHaveAttribute('title', '로그인한 뒤 질문할 수 있습니다.')
  expect(fetcher).not.toHaveBeenCalled()
})

it('does not restore a completed conversation when returning to its previous business', async () => {
  setup()
  await ask('A 가게에만 있던 질문')
  await screen.findByText(answer.answer)
  act(() => useSelectedBusiness.getState().select('biz_b'))
  await screen.findByText(context.suggestedQuestions[0]!)
  act(() => useSelectedBusiness.getState().select('biz_a'))
  await screen.findByText(context.suggestedQuestions[0]!)
  expect(screen.queryByText('A 가게에만 있던 질문')).not.toBeInTheDocument()
  expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
})

// ── 외부 근거 증적 (BR-045 · S15P21A308-451) ──────────────────────
//
// 계약이 표시를 조건이 아니라 의무로 둔다. 숫자만 보여 주면 사용자는 그것이
// 어느 동네·어느 시점 자료인지 모른 채 자기 가게와 비교한다.

const areaSource = {
  sourceId: 'src_2',
  type: 'EXTERNAL' as const,
  label: '성수2가3동 한식음식점',
  reference: null,
  provider: '서울열린데이터광장',
  dataset: '서울시 상권분석서비스(추정매출-행정동)',
  region: { code: '11200690', name: '성수2가3동' },
  period: { from: '2026-04-01', to: '2026-06-30' },
  updatedAt: '2026-08-01T00:00:00+09:00',
  retrievedAt: '2026-09-17T10:05:03+09:00',
  freshness: 'CURRENT' as const,
  navigation: null,
}

it('shows the provider, region, period and refresh date of external evidence', () => {
  const line = externalEvidence(areaSource)!
  expect(line).toContain('서울열린데이터광장')
  expect(line).toContain('성수2가3동')
  expect(line).toContain('2026-04-01 ~ 2026-06-30')
  expect(line).toContain('갱신 2026-08-01')
})

it('says so when the external figures are stale', () => {
  expect(externalEvidence({ ...areaSource, freshness: 'STALE' })).toContain('오래된 자료')
})

it('adds no evidence line to internal sources', () => {
  // 내 가게·계획 근거에는 제공 기관이 없다. 빈 줄을 그리지 않는다.
  expect(
    externalEvidence({
      sourceId: 'src_1',
      type: 'STORE',
      label: '내 가게 금융 데이터',
      reference: { resourceType: 'FINANCIAL_TWIN', referenceId: '', version: 17 },
      provider: null,
      dataset: null,
      region: null,
      period: null,
      updatedAt: null,
      retrievedAt: null,
      freshness: null,
      navigation: null,
    }),
  ).toBeNull()
})

// ── 인용한 수치를 먼저 보인다 (S15P21A308-454) ────────────────────

it('shows only the figures the answer cited, and unfolds the rest on demand', async () => {
  // 조회한 것을 모두 그리면 "이번 달 남는 돈 얼마야" 에 최저 잔액·안전마진까지
  // 카드로 떠서 무엇이 답이고 무엇이 곁다리인지 알 수 없었다.
  const withExtras = {
    ...answer,
    answer: '현재 현금 잔액은 1,234,567원입니다.',
    metrics: [
      answer.metrics[0],
      {
        code: 'SAFETY_MARGIN',
        label: '안전마진',
        value: -400000,
        unit: 'KRW',
        period: { from: '2026-09-01', to: '2027-08-31' },
        sourceIds: ['src_1'],
        cited: false,
      },
    ],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : withExtras))
  signIn()
  await ask()

  expect(await screen.findByText('확정 순현금흐름')).toBeInTheDocument()
  expect(screen.queryByText('안전마진')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: /함께 조회한 수치/ }))
  expect(screen.getByText('안전마진')).toBeInTheDocument()
})

it('shows every figure when the answer cited none', async () => {
  // 폐기된 답변에서도 수치는 화면에 남는 유일한 근거다 (FR-AI-013).
  const discarded = {
    ...answer,
    answer: null,
    answerStatus: 'DISCARDED',
    notice: '표시하지 않습니다.',
    metrics: [{ ...answer.metrics[0], cited: false }],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : discarded))
  signIn()
  await ask()

  expect(await screen.findByText('확정 순현금흐름')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /함께 조회한 수치/ })).toBeNull()
})

// ── 출처에서 원본 근거로 이동 (FE-024 완료 조건 · S15P21A308-310) ──

it('routes internal sources to the screen that owns them', () => {
  // 내부 경로는 프런트가 만든다 — 서버가 문자열로 만들면 라우팅을 바꿀 때마다
  // 배포가 묶인다. 서버는 resourceType 만 준다.
  const internal = (resourceType: string) =>
    sourceLink({
      sourceId: 'src_1',
      type: 'PLAN',
      label: '근거',
      reference: { resourceType, referenceId: '', version: 1 },
      provider: null,
      dataset: null,
      region: null,
      period: null,
      updatedAt: null,
      retrievedAt: null,
      freshness: null,
      navigation: null,
    })

  expect(internal('FINANCIAL_TWIN')?.href).toBe('/diagnosis')
  expect(internal('SIMULATION_RESULT')?.href).toBe('/scenarios/result')
  expect(internal('SCENARIO')?.href).toBe('/scenarios/saved')
  // 최근 알림 근거는 알림 화면으로 간다 (Spec 2026-09-26 C2).
  expect(internal('ALERT')?.href).toBe('/alerts')
  expect(internal('FINANCIAL_TWIN')?.external).toBe(false)
})

it('never guesses a screen for an unknown resource type', () => {
  // 엉뚱한 화면으로 보내는 것보다 링크가 없는 편이 낫다.
  expect(
    sourceLink({
      ...areaSource,
      type: 'PLAN',
      reference: { resourceType: 'WHAT_IS_THIS', referenceId: '', version: 1 },
      navigation: null,
    }),
  ).toBeNull()
})

it('uses only the href the server built for external sources', () => {
  // 프런트가 조립하게 두면 결국 LLM 이 준 문자열을 쓰게 된다.
  expect(
    sourceLink({
      ...areaSource,
      navigation: { kind: 'EXTERNAL', href: 'https://data.seoul.go.kr/x', label: '원본' },
    }),
  ).toEqual({ href: 'https://data.seoul.go.kr/x', label: '원본 자료 보기', external: true })

  expect(sourceLink(areaSource)).toBeNull()
})

// ── 말로 하는 시뮬레이션 (Spec 2026-09-26 §E) ─────────────────────

const months = Array.from({ length: 12 }, (_, i) =>
  new Date(Date.UTC(2026, 9 + i, 1)).toISOString().slice(0, 7),
)
const whatIf = {
  ...answer,
  answer: '12월에 알바를 뽑아도 가장 빠듯한 2027년 3월 월말 잔액이 24,300,000원이에요.',
  metrics: [],
  chart: {
    kind: 'MONTHLY_BALANCE',
    months,
    series: [
      { key: 'BASELINE', label: '지금 그대로', values: months.map((_, i) => 30_000_000 + i * 100_000) },
      { key: 'PLAN', label: '이 계획', values: months.map((_, i) => 30_000_000 - i * 500_000) },
    ],
    reserve: 5_000_000,
  },
  actions: [
    {
      type: 'OPEN_SIMULATION',
      label: '이 계획으로 시뮬레이션 열기',
      payload: {
        presetId: 'hire-part-timer',
        title: '알바 채용',
        amount: 1_200_000,
        startMonth: '2026-12',
        durationMonths: 10,
      },
    },
  ],
}

it('draws the baseline and plan balances with the reserve line, then opens the simulation without saving', async () => {
  const { fetcher } = setup((path) => Response.json(path.endsWith('/context') ? context : whatIf))
  signIn()
  window.location.hash = 'aichat'
  await ask('12월에 월 120만원에 알바 한 명 더 뽑으면?')

  const chart = await screen.findByRole('img', { name: /지금 그대로와 이 계획 비교/ })
  expect(chart.querySelector('[data-series="BASELINE"]')).not.toBeNull()
  expect(chart.querySelector('[data-series="PLAN"]')).not.toBeNull()
  expect(chart.querySelector('[data-series="RESERVE"]')).not.toBeNull()
  // 두 선 끝 라벨은 서버 라벨과 마지막 달 값을 만원으로 적을 뿐이다. 화면이 금액을 다시 계산하지 않는다.
  expect(chart.querySelector('[data-end="BASELINE"]')).toHaveTextContent('지금 그대로3,110만원')
  expect(chart.querySelector('[data-end="PLAN"]')).toHaveTextContent('이 계획2,450만원')
  // 최소 유지 잔액 기준선에 라벨이 붙고, 그 아래는 위험 구간으로 옅게 칠한다.
  expect(within(chart).getByText('최소 유지 잔액 500만원')).toBeInTheDocument()
  expect(chart.querySelector('[data-band="RISK"]')).not.toBeNull()
  expect(screen.getByText(/「알바 채용」 · 120만원 · 2026년 12월부터 · 10개월/)).toBeInTheDocument()

  const calls = fetcher.mock.calls.length
  fireEvent.click(screen.getByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' }))
  expect(window.location.hash).toBe('#sim-pick')
  // 버튼은 화면 메모리에 조건을 담고 이동할 뿐이다 — 카드·시나리오를 만드는 요청을 보내지 않는다 (FR-AI-020).
  expect(fetcher.mock.calls.length).toBe(calls)
  expect(takeChatHandoff()).toEqual(whatIf.actions[0]!.payload)
  expect(takeChatHandoff()).toBeNull()
})

it('hands every plan of a basket to the simulation and labels the combined line as the server does', async () => {
  // 계획 바구니 (Spec 2026-09-27-chat-plan-basket 화면 2·3).
  const plans = [
    { presetId: 'hire-employee', title: '직원 채용', amount: 1_200_000, startMonth: '2026-12', durationMonths: null },
    { presetId: 'rent-equipment', title: '장비 렌탈', amount: 300_000, startMonth: '2026-12', durationMonths: null },
  ]
  const basket = {
    ...whatIf,
    chart: {
      ...whatIf.chart,
      series: [whatIf.chart.series[0]!, { ...whatIf.chart.series[1]!, label: '계획 2개 함께' }],
    },
    actions: [{ ...whatIf.actions[0]!, payload: { ...plans[0]!, items: plans } }],
  }
  const { fetcher } = setup((path) => Response.json(path.endsWith('/context') ? context : basket))
  signIn()
  window.location.hash = 'aichat'
  await ask('직원 채용이랑 장비 렌탈 같이 하면?')

  const chart = await screen.findByRole('img', { name: /지금 그대로와 이 계획 비교/ })
  expect(chart.querySelector('[data-end="PLAN"]')).toHaveTextContent('계획 2개 함께2,450만원')
  expect(screen.getByText(/「직원 채용」 120만원 · 「장비 렌탈」 30만원 · 2026년 12월부터/)).toBeInTheDocument()

  const calls = fetcher.mock.calls.length
  fireEvent.click(screen.getByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' }))
  expect(fetcher.mock.calls.length).toBe(calls)
  expect(takeChatHandoff()?.items).toEqual(plans)
})

it('keeps the engine chart when the sentence was discarded', async () => {
  const discarded = { ...whatIf, answer: null, answerStatus: 'DISCARDED', notice: '표시하지 않습니다.' }
  setup((path) => Response.json(path.endsWith('/context') ? context : discarded))
  signIn()
  await ask('12월에 월 120만원에 알바 한 명 더 뽑으면?')

  expect(await screen.findByText('표시하지 않습니다.')).toBeInTheDocument()
  expect(screen.getByRole('img', { name: /지금 그대로와 이 계획 비교/ })).toBeInTheDocument()
})

// ── 수치 카드의 출처·기간을 되풀이하지 않는다 (Spec 2026-09-26-ai-answer-polish 4) ──

const whatIfSource = '지금 가게 흐름에 이 계획을 더한 가정 계산 (저장 안 함)'
const yearPeriod = { from: '2026-09-01', to: '2027-08-31' }
const whatIfWithMetrics = {
  ...whatIf,
  answer: '이 계획대로면 2027년 3월이 가장 빠듯하고 월말 잔액은 29,700,000원이에요.',
  metrics: [
    {
      code: 'WHAT_IF_PLAN_MIN_BALANCE',
      label: '이 계획을 시작한 뒤 가장 빠듯한 달(2027년 3월) 월말 잔액',
      value: 29_700_000,
      unit: 'KRW',
      period: { from: '2027-03-01', to: '2027-03-31' },
      sourceIds: ['src_1'],
      cited: true,
    },
    {
      code: 'WHAT_IF_ENDING_GAP',
      label: '1년 뒤 지금 그대로보다 적게 남는 돈',
      value: 10_800_000,
      unit: 'KRW',
      period: yearPeriod,
      sourceIds: ['src_1'],
      cited: true,
    },
    {
      code: 'WHAT_IF_RESERVE_MARGIN',
      label: '가장 빠듯한 달에도 최소 유지 잔액보다 여유 있는 돈',
      value: 24_700_000,
      unit: 'KRW',
      period: yearPeriod,
      sourceIds: ['src_1'],
      cited: true,
    },
  ],
  sources: [
    { sourceId: 'src_1', type: 'STORE', label: whatIfSource, reference: { resourceType: 'FINANCIAL_TWIN', version: 17 } },
  ],
}

it('shows a single source once per answer and a shared period once, not on every figure', async () => {
  setup((path) => Response.json(path.endsWith('/context') ? context : whatIfWithMetrics))
  signIn()
  await ask('12월부터 월 120만원으로 알바 한 명 뽑으면 어때?')

  expect(await screen.findByText('1년 뒤 지금 그대로보다 적게 남는 돈')).toBeInTheDocument()
  // 출처 칩 하나뿐 — 카드 세 장에 같은 긴 이름을 되풀이하지 않는다.
  expect(screen.getAllByText(whatIfSource)).toHaveLength(1)
  // 두 카드가 같은 1년 기간이다. 표 위에 한 번만 적는다.
  expect(screen.getAllByText(/2026-09-01 ~ 2027-08-31/)).toHaveLength(1)
  expect(screen.getByText('기간 2026-09-01 ~ 2027-08-31')).toBeInTheDocument()
  // 다른 기간인 카드는 자기 기간을 그대로 보인다.
  expect(screen.getByText('2027-03-01 ~ 2027-03-31')).toBeInTheDocument()
})

it('keeps per-figure sources when an answer mixes sources', async () => {
  const mixed = {
    ...answer,
    answer: '8월 매출은 동네 평균의 61.3%예요.',
    metrics: [
      { ...answer.metrics[0], code: 'POS_SALES_2026_08', label: '2026-08 매출(POS 기준)', sourceIds: ['src_1'] },
      {
        code: 'AREA_AVG_MONTHLY_SALES',
        label: '역삼1동 한식음식점 점포당 월평균 매출',
        value: 33_121_634,
        unit: 'KRW',
        period: { from: '2026-04-01', to: '2026-06-30' },
        sourceIds: ['src_2'],
        cited: true,
      },
    ],
    sources: [answer.sources[0], { ...areaSource, sourceId: 'src_2' }],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : mixed))
  signIn()
  await ask('우리 가게 매출이 우리 동네 한식당 평균보다 높아?')

  expect(await screen.findByText('역삼1동 한식음식점 점포당 월평균 매출')).toBeInTheDocument()
  // 칩 하나 + 그 출처의 카드 하나. 출처가 둘이면 어느 수치가 어디서 왔는지 카드에 적는다.
  expect(screen.getAllByText('내 가게 금융 데이터')).toHaveLength(2)
  expect(screen.getAllByText(areaSource.label)).toHaveLength(2)
  // 기간이 서로 다르면 카드마다 적는다.
  expect(screen.getByText('2026-08-01 ~ 2026-08-31')).toBeInTheDocument()
})

it('asks back with a malformed chart: draws nothing and offers no simulation button', async () => {
  const chart = { ...whatIf.chart, months: months.slice(0, 3) }
  const clarify = {
    ...answer,
    answer: '「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요.',
    metrics: [],
    chart,
    actions: [{ ...whatIf.actions[0]!, payload: { ...whatIf.actions[0]!.payload, amount: null } }],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : clarify))
  signIn()
  await ask('12월에 알바 한 명 더 뽑으면?')

  expect(await screen.findByText(clarify.answer)).toBeInTheDocument()
  // 선 길이가 달 수와 다르면 그리지 않는다 — 틀린 선보다 없는 편이 낫다.
  expect(screen.queryByRole('img', { name: /지금 그대로와 이 계획 비교/ })).toBeNull()
  // 계산하지 않은 되묻기에는 시뮬레이션으로 가는 버튼·초안 줄이 없다 (Spec 2026-09-26-chat-demo-polish-2 8).
  expect(screen.queryByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' })).toBeNull()
  expect(screen.queryByText(/「알바 채용」 · 2026년 12월부터/)).toBeNull()
})

// 되묻기에는 서버가 버튼을 보내지 않는다. 버튼이 온 그래프 없는 답(챗봇이 계산하지 못하는 비율 카드)은
// 시뮬레이션으로 안내하므로 버튼을 보인다.
it('shows the simulation button the server sent with an answer that has no chart', async () => {
  const ratio = {
    ...answer,
    answer: '가격 인상처럼 비율로 바뀌는 계획은 시뮬레이션에서 계산해 주세요.',
    metrics: [],
    chart: null,
    actions: whatIf.actions,
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : ratio))
  signIn()
  await ask('가격을 10% 올리면?')
  expect(await screen.findByText(ratio.answer)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' })).toBeInTheDocument()
})

// ── 최적 시작 달·한도 찾기 (Spec 2026-09-26-chat-explore-tools) ─────────

const startValues = [0, 1_000_000, 1_000_000, 1_000_000, 1_500_000, 2_000_000, 3_000_000, 4_000_000, 5_000_000,
  6_000_000, 7_000_000, 8_000_000]
const bestStart = {
  ...answer,
  answer: '계산해 보니 2027년 9월에 시작할 때 가장 여유가 있어요(가장 낮은 월말 잔액 8,000,000원).',
  metrics: [],
  chart: {
    kind: 'START_MONTH_COMPARISON',
    months,
    series: [{ key: 'PLAN_MIN_BY_START', label: '시작 달별 가장 적은 월말 잔액', values: startValues }],
    reserve: 500_000,
  },
  actions: [
    {
      type: 'OPEN_SIMULATION',
      label: '이 계획으로 시뮬레이션 열기',
      payload: { presetId: null, title: '인테리어', amount: 2_000_000, startMonth: months[11], durationMonths: 1 },
    },
  ],
}

it('draws one bar per start month, marks the roomiest and tightest, and only navigates', async () => {
  const { fetcher } = setup((path) => Response.json(path.endsWith('/context') ? context : bestStart))
  signIn()
  window.location.hash = 'aichat'
  await ask('인테리어 200만원, 언제 하는 게 제일 안전해?')

  const chart = await screen.findByRole('img', { name: '시작 달별 가장 적은 월말 잔액 비교' })
  expect(chart.querySelectorAll('rect[data-month]')).toHaveLength(12)
  expect(chart.querySelector('[data-rank="BEST"]')?.getAttribute('data-month')).toBe(months[11])
  expect(chart.querySelector('[data-rank="WORST"]')?.getAttribute('data-month')).toBe(months[0])
  expect(chart.querySelector('[data-series="RESERVE"]')).not.toBeNull()
  // 가장 큰 막대는 "추천" 이 아니라 1년 최저 잔액을 가장 덜 낮추는 달이다 (FR-AI-009).
  expect(chart.querySelector('[data-callout="BEST"]')).toHaveTextContent('800만원가장 덜 낮춰요')
  expect(chart.closest('figure')).not.toHaveTextContent('추천')
  // 범례는 서버 값을 만원으로 적을 뿐이다.
  expect(screen.getByText(/가장 덜 낮추는 시작 달 9월 · 800만원/)).toBeInTheDocument()
  expect(screen.getByText(/가장 빠듯한 시작 달 10월 · 0만원/)).toBeInTheDocument()
  // 두 선 그래프는 그리지 않는다.
  expect(screen.queryByRole('img', { name: /지금 그대로와/ })).toBeNull()
  expect(screen.getByText(/「인테리어」 · 200만원 · 2027년 9월부터 · 1개월/)).toBeInTheDocument()

  const calls = fetcher.mock.calls.length
  fireEvent.click(screen.getByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' }))
  expect(window.location.hash).toBe('#sim-pick')
  expect(fetcher.mock.calls.length).toBe(calls)
  expect(takeChatHandoff()).toEqual(bestStart.actions[0]!.payload)
})

it('never draws a malformed start-month chart', async () => {
  const broken = {
    ...bestStart,
    chart: { ...bestStart.chart, series: [{ ...bestStart.chart.series[0]!, values: startValues.slice(0, 5) }] },
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : broken))
  signIn()
  await ask('인테리어 200만원, 언제 하는 게 제일 안전해?')

  expect(await screen.findByText(bestStart.answer)).toBeInTheDocument()
  expect(screen.queryByRole('img', { name: '시작 달별 가장 적은 월말 잔액 비교' })).toBeNull()
})

it('draws the amount limit with the existing two-line chart under its own label', async () => {
  const limit = {
    ...whatIf,
    answer: '계산해 보니 매달 1,040,000원까지는 최소 유지 잔액을 지켜요.',
    chart: {
      kind: 'AMOUNT_LIMIT',
      months,
      series: [
        { key: 'BASELINE', label: '지금 그대로', values: months.map((_, i) => 2_000_000 + i * 1_000_000) },
        { key: 'PLAN_AT_LIMIT', label: '찾은 한도 금액으로', values: months.map((_, i) => 960_000 - i * 40_000) },
      ],
      reserve: 500_000,
    },
    actions: [
      {
        type: 'OPEN_SIMULATION',
        label: '이 계획으로 시뮬레이션 열기',
        payload: { presetId: null, title: '인건비', amount: 1_040_000, startMonth: months[0], durationMonths: 12 },
      },
    ],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : limit))
  signIn()
  await ask('월 인건비 얼마까지 늘려도 괜찮아?')

  const chart = await screen.findByRole('img', { name: /지금 그대로와 찾은 한도 금액 비교/ })
  expect(chart.querySelector('[data-series="BASELINE"]')).not.toBeNull()
  expect(chart.querySelector('[data-series="PLAN_AT_LIMIT"]')).not.toBeNull()
  expect(chart.querySelector('[data-series="RESERVE"]')).not.toBeNull()
  expect(screen.getByText('찾은 한도 금액으로 쓸 때의 월말 잔액 (만원)')).toBeInTheDocument()
  expect(screen.getByTestId('limit-marker')).toHaveTextContent('이 금액까지 최소 잔액 위')
  expect(chart.querySelector('[data-pin="LOWEST"]')).toHaveTextContent(/가장 빠듯한 달9월 · /)
  expect(screen.getByText(/「인건비」 · 104만원 · 2026년 10월부터 · 12개월/)).toBeInTheDocument()
})

// ── 그래프 주석의 가장 낮은 달은 계획 시작 이후에서 고른다 (Spec 2026-09-26-chat-demo-polish-2 3) ──

it.each([
  ['MONTHLY_BALANCE', 'PLAN', '2026-12', '3월 · 2,500만원'],
  ['AMOUNT_LIMIT', 'PLAN_AT_LIMIT', '2026-12', '3월 · 2,500만원'],
  // 시작 달이 없거나 그래프 밖이면 전체에서 고른다.
  ['MONTHLY_BALANCE', 'PLAN', null, '10월 · 2,000만원'],
  ['MONTHLY_BALANCE', 'PLAN', '2028-01', '10월 · 2,000만원'],
])('pins the tightest month of %s (%s) from plan start %s', async (
  kind, key, startMonth, expected,
) => {
  // 10월(시작 전)이 전체 최저, 2027년 3월이 시작 후 최저다.
  const planValues = months.map((_, i) =>
    i === 0 ? 20_000_000 : i === 5 ? 25_000_000 : 30_000_000,
  )
  const response = {
    ...whatIf,
    chart: {
      ...whatIf.chart,
      kind,
      series: [whatIf.chart.series[0]!, { key, label: '이 계획', values: planValues }],
    },
    actions: [{ ...whatIf.actions[0]!, payload: { ...whatIf.actions[0]!.payload, startMonth } }],
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : response))
  signIn()
  await ask('12월부터 월 120만원으로 알바 한 명 뽑으면?')

  const chart = await screen.findByRole('img', { name: /월별 월말 잔액/ })
  const pin = chart.querySelector('[data-pin="LOWEST"]')!
  expect(within(pin as HTMLElement).getByText('가장 빠듯한 달')).toBeInTheDocument()
  expect(within(pin as HTMLElement).getByText(expected)).toBeInTheDocument()
})

// ── 대화형 에이전트·상권 인사이트 (Spec 2026-09-27-chat-agent-and-area-insights) ──

it('shows the collected conditions above each answer and checks in the slot filled this turn', async () => {
  const asking = {
    ...answer,
    answer: '「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요.',
    metrics: [],
    collect: {
      tool: 'WHAT_IF_SIMULATE',
      title: '알바 채용',
      presetId: 'hire-part-timer',
      amount: null,
      startMonth: null,
      durationMonths: null,
      missing: ['AMOUNT', 'START_MONTH'],
    },
  }
  const next = {
    ...asking,
    answer: '언제부터 시작할지 알려 주세요.',
    collect: { ...asking.collect, amount: 1_200_000, missing: ['START_MONTH'] },
  }
  let turn = 0
  setup((path) => Response.json(path.endsWith('/context') ? context : turn++ === 0 ? asking : next))
  await ask('알바 한 명 뽑으면?')
  await screen.findByText(asking.answer)
  const [first] = screen.getAllByTestId('collect-card')
  // 카드는 답 문장보다 위에 있다.
  expect(
    first!.compareDocumentPosition(screen.getByText(asking.answer)) & Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy()
  expect(first!.querySelector('[data-slot="AMOUNT"]')).toHaveAttribute('data-first', 'true')

  await ask('월 120만원')
  await screen.findByText(next.answer)
  const second = screen.getAllByTestId('collect-card')[1]!
  expect(second.querySelector('[data-slot="AMOUNT"]')).toHaveTextContent('120만원')
  expect(second.querySelector('[data-slot="AMOUNT"]')).toHaveClass('lfc-slot-in')
  expect(second.querySelector('[data-slot="WHAT"]')).not.toHaveClass('lfc-slot-in')
  expect(second.querySelector('[data-slot="START_MONTH"]')).toHaveAttribute('data-first', 'true')
})

it('adds no collected-conditions card to an answer without collect', async () => {
  setup()
  await ask()
  await screen.findByText(answer.answer)
  expect(screen.queryByTestId('collect-card')).toBeNull()
})

it('draws an area ranking answer and treats it as a drawable chart', async () => {
  const rankingAnswer = {
    ...answer,
    answer: '강남구 한식음식점 22개 동 중 우리 동네는 3위예요.',
    metrics: [
      { ...answer.metrics[0], code: 'AREA_RANK_POSITION', label: '우리 동네 순위', value: 3, unit: 'COUNT' },
      { ...answer.metrics[0], code: 'AREA_RANK_TOTAL', label: '같은 구 동 수', value: 22, unit: 'COUNT' },
    ],
    chart: {
      kind: 'AREA_RANKING',
      months: ['역삼2동', '대치4동', '역삼1동'],
      series: [{ key: 'AREA_PER_STORE_SALES', label: '점포당 월평균 매출', values: [52_000_000, 45_000_000, 38_000_000] }],
      reserve: null,
      highlight: 2,
    },
    actions: whatIf.actions,
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : rankingAnswer))
  await ask('강남구에서 우리 동네는 몇 등이야?')
  expect(await screen.findByTestId('rank-badge')).toHaveTextContent('22개 동 중3위')
  expect(screen.getByRole('list', { name: '동네별 점포당 월평균 매출 순위' })).toBeInTheDocument()
  // 수치 표의 순위도 "3개" 가 아니라 "3위" 다.
  expect(screen.getAllByText('3위')).toHaveLength(2)
  expect(screen.queryByText('3개')).toBeNull()
  // 그릴 수 있는 차트이므로 서버가 보낸 버튼을 거두지 않는다.
  expect(screen.getByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' })).toBeInTheDocument()
})

it('draws nothing for a malformed area chart and withholds the button that would lead to it', async () => {
  const broken = {
    ...answer,
    chart: {
      kind: 'AREA_TREND',
      months: ['2025년 1분기', '2025년 2분기'],
      series: [{ key: 'AREA_PER_STORE_SALES', label: '동네', values: [1, 2] }],
      reserve: null,
      highlight: null,
    },
    actions: whatIf.actions,
  }
  setup((path) => Response.json(path.endsWith('/context') ? context : broken))
  await ask('동네 추세랑 비교해줘')
  await screen.findByText(answer.answer)
  expect(screen.queryByRole('img', { name: /분기별/ })).toBeNull()
  expect(screen.queryByRole('button', { name: '이 조건 그대로 시뮬레이션 열기' })).toBeNull()
})
