/**
 * QA-004 통합 검증 ④ — 편집 세션의 저장 경계와 그래프 지표.
 *
 * 인수 기준 (Jira `S15P21A308-275` 6·7번):
 * "undo/redo·배치 메모 복원/삭제가 서버 최종 Result/ACTIVE 를 변경하지 않는다.
 *  최종 성공 Job 결과만 영속 저장·활성화한다."
 * "배치 그래프는 월말 잔액, 대시보드는 순현금흐름을 표시한다.
 *  타임라인 가로 스크롤에서도 버튼·금액·카드명에 접근할 수 있다."
 *
 * <h2>왜 화면을 띄우는가</h2>
 * `layoutHistory` 가 순수 함수라는 사실만으로는 "서버를 부르지 않는다" 를 증명하지 못한다 —
 * 화면이 그 옆에서 `RES-01/02/03` 을 부를 수 있다. 그래서 실제 배치 화면에서 고정·메모를
 * 조작하고 **나간 요청 전부**를 본다 (`PROTOTYPE_FINAL_ALIGNMENT.md` §3).
 */
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import '@/app/prototype/designReadiness.test-fixture'
import { PrototypeV7App } from '@/app/prototype'
import { createChartMonths } from '@/features/dashboard/model'
import { demoDashboard } from '@/features/dashboard/sample'

/** 이번 세션에서 나간 모든 요청. 메서드까지 남겨 조회와 쓰기를 구분한다. */
let calls: { url: string; method: string }[] = []

const renderApp = () =>
  render(
    <QueryClientProvider
      client={
        new QueryClient({
          defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
        })
      }
    >
      <PrototypeV7App editorLive={false} />
    </QueryClientProvider>,
  )

beforeEach(() => {
  window.scrollTo = vi.fn()
  calls = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      calls.push({ url: String(input), method: (init?.method ?? 'GET').toUpperCase() })
      return new Response('{}', { status: 200, headers: { 'content-type': 'application/json' } })
    }),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.location.hash = ''
})

/** `RES-01` 영속 저장 · `RES-02` 활성화 · `RES-03` 재평가로 나간 요청. */
const persistCalls = () =>
  calls.filter(
    (c) =>
      c.method !== 'GET' &&
      (/\/simulation-results/.test(c.url) ||
        /\/activate$/.test(c.url) ||
        /\/reevaluate$/.test(c.url)),
  )

/** 쓰기 요청 전부. 편집 세션은 어떤 쓰기도 하지 않아야 한다. */
const writeCalls = () => calls.filter((c) => c.method !== 'GET')

describe('인수 ⑥ 편집 세션의 조작은 서버 최종 결과·ACTIVE 를 건드리지 않는다', () => {
  it('카드 고정·해제가 RES-01/02/03 을 부르지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    // 되돌리기·다시 실행은 배치 화면에서 뺐다 — 남은 편집 조작인 고정으로 본다.
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)
    await user.click(screen.getByTitle('고정 해제'))
    await user.click(screen.getAllByTitle('이 카드 고정')[0]!)

    // 화면 상태는 바뀌었다 — 아무 일도 안 일어난 것이 아니다.
    expect(screen.getByTitle('고정 해제')).toBeInTheDocument()
    expect(persistCalls()).toEqual([])
    expect(writeCalls()).toEqual([])
  })

  it('배치 메모 저장·복원·삭제가 RES-01/02/03 을 부르지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    await user.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    await user.click(screen.getByRole('button', { name: '지금 배치 저장' }))
    await user.click(screen.getByRole('button', { name: '메모 1' }))
    await user.click(screen.getByRole('button', { name: '배치 메모 1 삭제' }))

    expect(screen.queryByRole('button', { name: '메모 1' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '메모 2' })).toBeInTheDocument()
    expect(persistCalls()).toEqual([])
    expect(writeCalls()).toEqual([])
  })

  it('배치 메모는 서버 버전이 아니라 이 화면의 임시 기록임을 알린다', () => {
    window.location.hash = 'sim-place'
    renderApp()

    // 서버의 ScenarioVersion/ResultVersion 과 같은 번호로 보이지 않게 안내한다.
    expect(screen.getByText(/배치 메모는.*화면/)).toBeInTheDocument()
  })
})

describe('인수 ⑦ 배치 그래프는 월말 잔액을 표시한다', () => {
  it('배치 그래프 제목이 월말 잔액과 단위를 밝힌다 — 순현금흐름이 아니다', () => {
    window.location.hash = 'sim-place'
    renderApp()

    // 월별 금액 표는 배치 화면에서 뺐다 — 그래프 머리가 지표와 단위를 말한다.
    expect(screen.getByText('달마다 통장에 남는 돈')).toBeInTheDocument()
    expect(screen.getByText('단위: 만원')).toBeInTheDocument()
    expect(screen.queryByText('월별 금액 표 보기')).not.toBeInTheDocument()
  })
})

describe('인수 ⑦ 대시보드는 순현금흐름을, 배치는 월말 잔액을 쓴다', () => {
  it('두 화면이 같은 12개월에서 서로 다른 지표를 읽는다 — 하나로 되돌리지 않는다', () => {
    const points = createChartMonths(demoDashboard)

    expect(points).toHaveLength(12)
    // 대시보드 막대는 순현금흐름이다.
    for (const point of points) expect(Number.isSafeInteger(point.netCashFlow)).toBe(true)

    // 월말 잔액은 같은 결과의 12칸에 따로 있다.
    const balances = demoDashboard.forecastMonthly.map((m) => m.endingBalance)
    expect(balances).toHaveLength(12)

    // 두 계열이 같은 값이 아니다 — 지표를 섞으면 여기서 걸린다.
    expect(points.map((p) => p.netCashFlow)).not.toEqual(balances)
  })

  it('달마다 월말 잔액은 앞 달 월말에 그 달 순현금흐름을 더한 값이다', () => {
    const months = demoDashboard.forecastMonthly

    for (let i = 1; i < months.length; i++) {
      expect(months[i]!.endingBalance).toBe(months[i - 1]!.endingBalance + months[i]!.netCashFlow)
    }
  })

  /**
   * `PROTOTYPE_FINAL_ALIGNMENT.md` §4 — "월말값만으로 월중 최저 잔액을 추정하지 않는다."
   *
   * 샘플의 `minimumBalance` 는 일 단위 최저(`riskResolution: 'DAILY'`, 11월 25일)이며
   * 12개 월말 잔액의 최솟값과 **다르다**. 둘이 같아지면 월중 위험을 월말값으로 대체한 것이다.
   */
  it('월중 최저 잔액을 월말 잔액의 최솟값으로 대체하지 않는다', () => {
    const monthEndMin = Math.min(...demoDashboard.forecastMonthly.map((m) => m.endingBalance))

    expect(demoDashboard.summary.riskResolution).toBe('DAILY')
    expect(demoDashboard.summary.minimumBalance).toBeLessThan(monthEndMin)
    // 최저 시점이 월말이 아니라 그 달 안의 날짜다.
    expect(demoDashboard.summary.minimumBalanceAt).toMatch(/^\d{4}-\d{2}-\d{2}$/)
  })

  it('순현금흐름이 음수인 달과 잔액이 부족한 날을 한계 문구로 구분한다', () => {
    const negativeMonths = demoDashboard.forecastMonthly.filter((m) => m.netCashFlow < 0)

    expect(negativeMonths.length).toBeGreaterThan(0)
    // 순현금이 음수여도 월말 잔액은 0원 이상이고 Cash Gap 이 없다.
    expect(negativeMonths.every((m) => m.endingBalance > 0)).toBe(true)
    expect(demoDashboard.summary.firstCashGapAt).toBeNull()
    expect(demoDashboard.summary.limitations).toContain(
      '순현금흐름이 음수인 달과 잔액이 부족한 날은 다릅니다.',
    )
  })

  it('월 순현금 -200만원·기초 현금 500만원이면 월말 300만원이다', () => {
    const openingBalance = 5_000_000
    const netCashFlow = -2_000_000

    expect(openingBalance + netCashFlow).toBe(3_000_000)
    // 음수 순현금흐름만으로 현금 부족이 아니다 (§4).
    expect(openingBalance + netCashFlow).toBeGreaterThan(0)
  })
})

describe('인수 ⑦ 타임라인 가로 스크롤에서도 버튼·금액·카드명에 접근할 수 있다', () => {
  it('타임라인은 이름 붙은 스크롤 영역이고 키보드 초점을 받는다', () => {
    window.location.hash = 'sim-place'
    renderApp()

    const timeline = screen.getByRole('region', { name: '1년 배치 스크롤' })
    expect(timeline).toHaveAttribute('tabindex', '0')
    expect(timeline).toHaveStyle({ overflowX: 'auto' })
  })

  it('배치 카드 버튼은 카드명·회차·기간을 접근 가능한 이름에 담는다', () => {
    window.location.hash = 'sim-place'
    renderApp()

    const timeline = screen.getByRole('region', { name: '1년 배치 스크롤' })
    const cards = within(timeline).getAllByRole('button', { name: /배치 \d+회차/ })

    expect(cards.length).toBeGreaterThan(0)
    for (const card of cards) {
      const name = card.getAttribute('aria-label')!
      // 카드명 · 회차 · 월이 모두 이름 안에 있다 — 시각적 위치에 의존하지 않는다.
      expect(name).toMatch(/^.+ 배치 \d+회차 · \d+월[–~]\d+월/)
      expect(card).toBeEnabled()
    }
    expect(cards.map((c) => c.getAttribute('aria-label'))).toContain(
      '직원 채용 배치 1회차 · 11월–12월',
    )
  })

  /**
   * **QA004-A — S15P21A308-463 에서 해결했다.**
   *
   * 예전에는 띠 버튼의 내용이 `+12%` 뿐이고 카드명이 `title` 에만 있어 보조기기에 비율만
   * 읽혔다. 이제 이름에 카드명·효과·기간이 함께 들어간다. 자세한 검증은
   * `src/app/prototype/accessibility.test.tsx` 의 463 절이 본다.
   */
  it('나비효과 띠 버튼이 어느 카드의 효과인지 말한다 (QA004-A)', () => {
    window.location.hash = 'sim-place'
    renderApp()

    const timeline = screen.getByRole('region', { name: '1년 배치 스크롤' })
    const band = within(timeline)
      .getAllByRole('button')
      .filter((b) => (b.getAttribute('aria-label') ?? '').includes('나비효과'))

    expect(band.length).toBeGreaterThan(0)
    for (const button of band) {
      const name = button.getAttribute('aria-label')!
      expect(name).toMatch(/^.+ 나비효과, .*\d+월부터 \d+월까지$/)
      // 비율만 읽히던 예전 이름으로 돌아가지 않는다.
      expect(name).not.toMatch(/^[+−]?\d+%/)
    }
  })

  it('타임라인을 읽지 못해도 같은 12개월 금액을 그래프 스크롤 영역에서 얻을 수 있다', () => {
    window.location.hash = 'sim-place'
    renderApp()

    // 그래프는 이름 붙은 스크롤 영역이다 — 좁은 화면에서 잘리지 않는다.
    const graph = screen.getByRole('region', { name: '월별 예상 잔액 그래프 스크롤' })
    expect(graph).toHaveAttribute('tabindex', '0')
    // 달마다 금액이 글자로 있다.
    expect(within(graph).getAllByText(/^-?[\d,]+$/).length).toBeGreaterThanOrEqual(12)
    expect(within(graph).getAllByText(/\d+월$/).length).toBeGreaterThanOrEqual(12)
  })
})
