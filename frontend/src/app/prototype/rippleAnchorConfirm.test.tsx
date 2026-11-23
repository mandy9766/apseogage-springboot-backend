import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * S15P21A308-462 — 카드를 옮기면 **직접 지정한 나비효과 구간의 확정이 풀린다** (선택안 B).
 *
 * <h2>왜 화면에서 보는가</h2>
 * 모듈 테스트(`effectForm.test.ts`)는 지문이 기준 실행 월을 담는다는 것만 본다. 그런데 이 결함은
 * **화면이 지문을 찍는 곳과 대조하는 곳이 서로 다른 기준 월을 보면** 그대로 남는다.
 * 그래서 실제 배치 화면에서 구간을 고르고 카드를 옮긴 뒤, **서버로 나가는 요청 본문**을 읽는다.
 *
 * <p>고치기 전에는 카드를 옮겨도 확정이 살아남아 `startOffsetMonths` 가 1 에서 0 으로 바뀐 채
 * 그대로 나갔다 — 화면은 사장님이 고른 12월을 그리는데 계약은 다른 상대 기간을 말했다.
 */

const MONTHS = [
  '2026-09',
  '2026-10',
  '2026-11',
  '2026-12',
  '2027-01',
  '2027-02',
  '2027-03',
  '2027-04',
  '2027-05',
  '2027-06',
  '2027-07',
  '2027-08',
]

const baseline = {
  twinVersion: 7,
  simulationReady: true,
  monthly: MONTHS.map((month) => ({
    month,
    revenue: 30_000_000,
    cost: 20_000_000,
    dataStatus: { revenue: 'AVAILABLE', cost: 'AVAILABLE' },
  })),
  baselineOperatingExpenseMonthly: MONTHS.map((month) => ({
    month,
    amount: 18_000_000,
    dataStatus: 'AVAILABLE',
  })),
  costComponents: [],
}

vi.mock('@/features/twin/useTwin', async (importOriginal) => {
  const original = await importOriginal<typeof import('@/features/twin/useTwin')>()
  return {
    ...original,
    useTwin: () => ({
      simulationReady: true,
      data: { twin: { twinVersion: 7, simulationReady: true }, baseline },
      error: null,
      loading: false,
      scope: { userId: 'u1', businessId: 'b1', storeId: 's1' },
    }),
  }
})

const { PrototypeV7App } = await import('./PrototypeV7App')

/** CARD-09 로 나간 요청 본문. 화면이 실제로 조립한 것이다. */
let card09Bodies: Record<string, unknown>[] = []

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
  card09Bodies = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('card-impact-summary')) {
        card09Bodies.push(JSON.parse(String(init?.body ?? '{}')))
        return Response.json({ status: 'AVAILABLE', summary: '요약입니다.', limitations: [] })
      }
      return Response.json({})
    }),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.location.hash = ''
})

const openRippleModal = async (user: ReturnType<typeof userEvent.setup>) =>
  user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)

/**
 * 지출 나비효과를 `from`~`to`(절대 월 index)로 **직접 지정하고 확정**한다.
 *
 * 비율을 먼저 넣는다 — `ripRange` 는 비율이 0 이면 구간을 돌려주지 않아, 달부터 고르면
 * 화면의 현재 구간이 기본값으로 되돌아온다.
 */
const confirmExpenseRipple = async (
  user: ReturnType<typeof userEvent.setup>,
  from: number,
  to: number,
) => {
  for (const fill of screen.queryAllByRole('button', { name: /합계 \d+% 넣기/ })) {
    await user.click(fill)
  }
  await user.selectOptions(screen.getByRole('combobox', { name: '지출 효과 시작 달' }), String(from))
  await user.selectOptions(screen.getByRole('combobox', { name: '지출 효과 종료 달' }), String(to))
  await user.click(screen.getByRole('button', { name: /시뮬레이션에 적용하기/ }))
}

const requestSummary = async (user: ReturnType<typeof userEvent.setup>, expected: number) => {
  await user.click(await screen.findByRole('button', { name: '요약 보기' }))
  await waitFor(() => expect(card09Bodies).toHaveLength(expected))
  return card09Bodies[expected - 1]!
}

const butterflyOf = (body: Record<string, unknown>) =>
  (body.effects as { effectRole: string; startOffsetMonths: number; durationMonths: number }[]).find(
    (e) => e.effectRole === 'BUTTERFLY',
  )

/** 배치 타임라인에서 첫 카드를 한 달 뒤로 옮긴다. */
const moveFirstCardRight = async (user: ReturnType<typeof userEvent.setup>) => {
  screen.getAllByRole('button', { name: /배치 1회차/ })[0]!.focus()
  await user.keyboard('{ArrowRight}')
}

const firstCardLabel = () =>
  screen.getAllByRole('button', { name: /배치 1회차/ })[0]!.getAttribute('aria-label')

describe('카드를 옮기면 직접 지정한 나비효과 확정이 풀린다 (S15P21A308-462)', () => {
  it('확정 직후에는 고른 구간이 기준 실행 월 기준 상대 월로 나간다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    expect(firstCardLabel()).toBe('직원 채용 배치 1회차 · 11월–12월')

    await openRippleModal(user)
    // 11월 시작 카드에 12월~2월 지출 효과를 직접 지정한다.
    await confirmExpenseRipple(user, 3, 5)

    await openRippleModal(user)
    const effect = butterflyOf(await requestSummary(user, 1))!

    expect(effect.startOffsetMonths).toBe(1)
    expect(effect.durationMonths).toBe(3)
  }, 30_000)

  /**
   * **이동 전에 요약을 부르지 않는다.** 한 번 부르고 나면 입력이 바뀔 때 버튼이 `STALE` 표시로
   * 바뀌므로, 버튼이 사라진 것이 확정 해제 때문인지 STALE 때문인지 가릴 수 없다.
   * 여기서는 확정 해제만 본다 — 아래 `다시 확인` 테스트가 그 반대편을 잡는다.
   */
  it('카드만 옮기면 효과가 계약에서 빠진다 — 바뀐 상대 월을 확정으로 보내지 않는다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    await openRippleModal(user)
    await confirmExpenseRipple(user, 3, 5)

    // 카드를 12월 시작으로 옮긴다. 고른 구간(12월~2월)은 절대 월이라 그대로다.
    await moveFirstCardRight(user)
    expect(firstCardLabel()).toBe('직원 채용 배치 1회차 · 12월–1월')

    await openRippleModal(user)
    // 확정이 풀려 설명할 확정 입력이 없다 — 요약을 부르지 않는다.
    expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
    expect(card09Bodies).toHaveLength(0)
  }, 30_000)

  it('옮긴 자리에서 다시 확인하면 그 자리의 상대 월로 나간다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    await openRippleModal(user)
    // `시뮬레이션에 적용하기` 가 모달을 닫는다 — 따로 닫지 않는다.
    await confirmExpenseRipple(user, 3, 5)

    await moveFirstCardRight(user)

    // 12월 시작 카드에서 같은 12월~2월 구간을 다시 확인한다.
    await openRippleModal(user)
    await confirmExpenseRipple(user, 3, 5)

    await openRippleModal(user)
    const effect = butterflyOf(await requestSummary(user, 1))!

    // 같은 절대 구간이지만 기준 실행 월이 12월이므로 상대 월은 0 이다.
    expect(effect.startOffsetMonths).toBe(0)
    expect(effect.durationMonths).toBe(3)
  }, 30_000)

  it('되돌려 제자리에 오면 확정이 되살아난다 — 이동 이력과 무관하게 결정적이다', async () => {
    window.location.hash = 'sim-place'
    const user = userEvent.setup()
    renderApp()

    await openRippleModal(user)
    // `시뮬레이션에 적용하기` 가 모달을 닫는다 — 따로 닫지 않는다.
    await confirmExpenseRipple(user, 3, 5)

    await moveFirstCardRight(user)
    await openRippleModal(user)
    expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '닫기' }))

    // 왼쪽으로 다시 옮겨 11월 시작에 되돌아온다.
    screen.getAllByRole('button', { name: /배치 1회차/ })[0]!.focus()
    await user.keyboard('{ArrowLeft}')
    expect(firstCardLabel()).toBe('직원 채용 배치 1회차 · 11월–12월')

    await openRippleModal(user)
    const effect = butterflyOf(await requestSummary(user, 1))!

    // 다시 확인하지 않아도 원래 확정이 그대로 살아난다.
    expect(effect.startOffsetMonths).toBe(1)
    expect(effect.durationMonths).toBe(3)
  }, 30_000)
})
