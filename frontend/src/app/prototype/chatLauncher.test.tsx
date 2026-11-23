import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { takeChatHandoff } from '@/features/scenario-draft/chatHandoff'
import { renderPrototype } from './renderPrototype'

// 떠다니는 챗봇 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 2).
// 패널을 닫아도·화면을 옮겨도 대화가 남고, 로그아웃·가게 전환에는 사라진다 (FR-AI-021).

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
  scenario: null,
}
const answer = {
  answer: '조회한 순현금흐름입니다.',
  answerStatus: 'VERIFIED',
  metrics: [],
  sources: [],
  basis: { twinVersion: 17 },
  warnings: [],
  limitations: [],
  followUpQuestions: [],
  elapsedMs: 120,
}
const months = Array.from({ length: 12 }, (_, i) =>
  new Date(Date.UTC(2026, 9 + i, 1)).toISOString().slice(0, 7),
)
const whatIf = {
  ...answer,
  answer: '12월에 알바를 뽑아도 가장 빠듯한 달 월말 잔액이 24,300,000원이에요.',
  chart: {
    kind: 'MONTHLY_BALANCE',
    months,
    series: [
      {
        key: 'BASELINE',
        label: '지금 그대로',
        values: months.map((_, i) => 30_000_000 + i * 100_000),
      },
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

let reply: unknown = answer
function stubFetch() {
  const fetcher = vi.fn(async (input: RequestInfo | URL, _init?: RequestInit) => {
    const path = String(input)
    if (path.endsWith('/ai/context')) return Response.json(context)
    if (path.endsWith('/ai/questions')) return Response.json(reply)
    if (/\/api\/v1\/businesses$/.test(path))
      return Response.json({
        content: [
          { businessId: 'biz_a', primaryStoreId: 'str_a', name: 'A 식당', role: 'OWNER' },
          { businessId: 'biz_b', primaryStoreId: 'str_b', name: 'B 식당', role: 'OWNER' },
        ],
      })
    return Response.json(
      { code: 'RESOURCE_NOT_FOUND', message: '없음', requestId: 'r' },
      { status: 404 },
    )
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
function signIn(userId = 'usr_a') {
  useSession
    .getState()
    .signIn(
      {
        accessToken: 'chat-access',
        refreshToken: 'chat-refresh',
        user: { userId, nickname: '사장님', email: null },
      },
      false,
    )
}
function go(hash: string) {
  act(() => {
    window.location.hash = hash
    window.dispatchEvent(new HashChangeEvent('hashchange'))
  })
}
const launcher = () => screen.queryByRole('button', { name: 'AI에게 물어보기' })
const panel = () => screen.queryByRole('dialog', { name: '앞서가게 AI' })
async function askInPanel(question: string) {
  const dialog = within(panel()!)
  await dialog.findByText(context.suggestedQuestions[0]!)
  fireEvent.change(dialog.getByRole('textbox', { name: 'AI에게 질문' }), {
    target: { value: question },
  })
  await waitFor(() => expect(dialog.getByRole('button', { name: '물어보기' })).toBeEnabled())
  fireEvent.click(dialog.getByRole('button', { name: '물어보기' }))
}

beforeAll(() => {
  window.scrollTo = vi.fn()
})
beforeEach(() => {
  reply = answer
  signIn()
  useSelectedBusiness.getState().select('biz_a')
})
afterEach(() => {
  cleanup()
  useSession.getState().clear()
  window.localStorage.clear()
  window.sessionStorage.clear()
  vi.unstubAllGlobals()
  takeChatHandoff()
  window.history.replaceState(null, '', '/')
})

describe('떠다니는 챗봇', () => {
  it('shows the mascot on an app screen but not on login, and the top menu has no AI item', () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    expect(launcher()).toBeInTheDocument()
    expect(launcher()!.querySelector('img')).toHaveAttribute('src', '/assets/images/mascot-chat.png')
    // 상단 메뉴에서 빠졌다. 메뉴는 두 개다.
    expect(screen.queryByRole('button', { name: 'AI에게 물어보기', current: 'page' })).toBeNull()
    expect(screen.getAllByRole('button', { name: 'AI에게 물어보기' })).toHaveLength(1)
    // 열기 전에는 챗봇을 올리지 않는다 — 질문 기준을 조회하지 않는다.
    expect(panel()).toBeNull()

    go('login')
    expect(launcher()).toBeNull()
  })

  it.each(['login', 'signup', 'guide', 'connect', 'business'])(
    'does not float over #%s',
    (route) => {
      stubFetch()
      window.history.replaceState(null, '', `/#${route}`)
      renderPrototype()
      expect(launcher()).toBeNull()
    },
  )

  it('does not float before sign-in', () => {
    stubFetch()
    useSession.getState().clear()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    expect(launcher()).toBeNull()
  })

  it('keeps the conversation after closing the panel and moving to another screen', async () => {
    const fetcher = stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    expect(panel()).toHaveAttribute('aria-modal', 'false')
    expect(launcher()).toBeNull()
    await askInPanel('이번 달 남는 돈 알려줘')
    expect(await within(panel()!).findByText(answer.answer)).toBeInTheDocument()

    fireEvent.click(within(panel()!).getByRole('button', { name: 'AI 대화 닫기' }))
    expect(panel()).toBeNull()
    expect(launcher()).toHaveFocus()
    // 패널 뒤 화면은 그대로 쓸 수 있다.
    expect(screen.getByText('아직 분석할 결과가 없어요')).toBeInTheDocument()

    go('saved')
    expect(window.location.hash).toBe('#saved')
    const contexts = () =>
      fetcher.mock.calls.filter(([path]) => String(path).endsWith('/ai/context')).length
    const before = contexts()
    fireEvent.click(launcher()!)
    const dialog = within(panel()!)
    expect(dialog.getByText('이번 달 남는 돈 알려줘')).toBeInTheDocument()
    expect(dialog.getByText(answer.answer)).toBeInTheDocument()
    expect(
      fetcher.mock.calls.filter(([path]) => String(path).endsWith('/ai/questions')),
    ).toHaveLength(1)
    // 닫힌 사이 저장한 계획을 물을 수 있게 다시 열 때 질문 기준만 새로 받는다. 대화는 그대로다.
    await waitFor(() => expect(contexts()).toBe(before + 1))
    expect(dialog.getByText(answer.answer)).toBeInTheDocument()
  })

  it('closes with Escape and keeps the conversation', async () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    await askInPanel('이번 달 남는 돈 알려줘')
    await within(panel()!).findByText(answer.answer)
    fireEvent.keyDown(within(panel()!).getByRole('textbox', { name: 'AI에게 질문' }), {
      key: 'Escape',
    })
    expect(panel()).toBeNull()
    fireEvent.click(launcher()!)
    expect(within(panel()!).getByText(answer.answer)).toBeInTheDocument()
  })

  it('grows to a near full-screen view and back, keeping the conversation and the chosen size', async () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    await askInPanel('이번 달 남는 돈 알려줘')
    await within(panel()!).findByText(answer.answer)
    const grow = within(panel()!).getByRole('button', { name: 'AI 대화 크게 보기' })
    fireEvent.click(grow)
    expect(document.querySelector('.lfchat-panel')).toHaveAttribute('data-size', 'large')
    expect(within(panel()!).getByRole('button', { name: 'AI 대화 작게 보기' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(panel()!).getByText(answer.answer)).toBeInTheDocument()
    // 닫았다 열어도 고른 크기 그대로다.
    fireEvent.click(within(panel()!).getByRole('button', { name: 'AI 대화 닫기' }))
    fireEvent.click(launcher()!)
    expect(document.querySelector('.lfchat-panel')).toHaveAttribute('data-size', 'large')
    fireEvent.click(within(panel()!).getByRole('button', { name: 'AI 대화 작게 보기' }))
    expect(document.querySelector('.lfchat-panel')).toHaveAttribute('data-size', 'side')
  })

  it('opens the panel for the old #aichat address over the screen being viewed', () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    go('aichat')
    expect(window.location.hash).toBe('#sim-empty')
    expect(panel()).toBeInTheDocument()
    expect(screen.getByText('아직 분석할 결과가 없어요')).toBeInTheDocument()
  })

  it('opens the panel over the first dashboard when the app starts at #aichat', () => {
    stubFetch()
    window.history.replaceState(null, '', '/#aichat')
    renderPrototype()
    expect(window.location.hash).toBe('#first')
    expect(panel()).toBeInTheDocument()
  })

  it('closes the panel on "이 조건 그대로 시뮬레이션 열기" and keeps the messages', async () => {
    const fetcher = stubFetch()
    reply = whatIf
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    await askInPanel('12월부터 월 120만원으로 알바 한 명 뽑으면?')
    const button = await within(panel()!).findByRole('button', {
      name: '이 조건 그대로 시뮬레이션 열기',
    })
    const calls = fetcher.mock.calls.length
    act(() => fireEvent.click(button))
    expect(window.location.hash).toBe('#sim-pick')
    expect(panel()).toBeNull()
    expect(launcher()).toBeInTheDocument()
    // 버튼은 조건을 화면 메모리에 담을 뿐이다 — 저장 요청이 없다 (FR-AI-020).
    expect(fetcher.mock.calls.slice(calls).some(([, init]) => init?.method === 'POST')).toBe(false)
    expect(takeChatHandoff()).toEqual(whatIf.actions[0]!.payload)

    fireEvent.click(launcher()!)
    expect(within(panel()!).getByText(whatIf.answer)).toBeInTheDocument()
  })

  it('forgets the conversation on logout and does not reopen for the next login', async () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    await askInPanel('로그아웃 전 질문')
    await within(panel()!).findByText(answer.answer)

    act(() => useSession.getState().clear())
    expect(launcher()).toBeNull()
    expect(panel()).toBeNull()
    expect(screen.queryByText('로그아웃 전 질문')).toBeNull()

    act(() => signIn())
    go('sim-empty')
    expect(panel()).toBeNull()
    fireEvent.click(launcher()!)
    await within(panel()!).findByText(context.suggestedQuestions[0]!)
    expect(screen.queryByText('로그아웃 전 질문')).toBeNull()
  })

  it('forgets the conversation when the selected business changes', async () => {
    stubFetch()
    window.history.replaceState(null, '', '/#sim-empty')
    renderPrototype()
    fireEvent.click(launcher()!)
    await askInPanel('A 식당 질문')
    await within(panel()!).findByText(answer.answer)

    act(() => useSelectedBusiness.getState().select('biz_b'))
    expect(screen.queryByText('A 식당 질문')).toBeNull()
    expect(screen.queryByText(answer.answer)).toBeNull()
    expect(panel()).toBeInTheDocument()
  })
})
