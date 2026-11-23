import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * S15P21A308-306 / FE-013 — **실제 화면에서 조립된** CARD-09 요청.
 *
 * <h2>왜 단위 테스트로는 부족했는가</h2>
 * `impactRequest` 에 `runs` 를 직접 여러 개 넣으면 비연속 실행 월이 잘 나온다. 그런데
 * 실제 경로에서 `runs` 를 만드는 `prototypeWindow.simRuns` 는 `offs = [0]` 으로 고정돼
 * **첫 회차 하나만** 돌려준다 — 배치 타임라인이 "최적 배치 하나" 를 그리기 위한 것이다.
 * 그래서 사장님이 10월·12월·2월을 골라도 계약에는 한 달만 실렸다.
 *
 * <p>여기서는 `SimWhen` 에서 실제로 세 달을 고르고, 배치 화면까지 진행해, 서버로 나가는
 * **요청 본문**을 그대로 읽는다 (`FR-SCN-030` · `BR-047` · `FR-SCN-019`).
 */

/** 기본 예상 12개월. `SIM_MONTHS` 는 9월부터 시작한다. */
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

/**
 * `renderPrototype` 을 쓰지 않는다 — 그 헬퍼는 `designReadiness.test-fixture` 를 함께 불러오고,
 * 그 픽스처가 `useTwin` 을 `scope: undefined` 로 모킹한다. 여기서는 **맥락이 있는** 화면이
 * 필요하므로 같은 Provider 를 직접 감싼다. 카드 선택 UI의 CARD-09 조립을 검증하므로
 * 저장형 초안 진입만 끈다. 실제 초안 저장 경로는 scenario-draft 테스트에서 검증한다.
 */
const { PrototypeV7App } = await import('./PrototypeV7App')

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

/**
 * 배치 화면에서 합산된 나비효과 비율을 확정한다 (`renderPrototype` 의 헬퍼와 같은 절차).
 * 겹친 효과는 확인 없이 합산하지 않으므로(BR-042) 사장님이 할 일을 그대로 밟는다.
 */
const confirmMergedRipples = async (user: ReturnType<typeof userEvent.setup>) => {
  const count = screen.queryAllByTitle('눌러서 나비효과 고치기').length
  for (let i = 0; i < count; i++) {
    await user.click(screen.queryAllByTitle('눌러서 나비효과 고치기')[i]!)
    for (const fill of screen.queryAllByRole('button', { name: /합계 \d+% 넣기/ })) {
      await user.click(fill)
    }
    await user.click(screen.getByRole('button', { name: /시뮬레이션에 적용하기/ }))
  }
}

/** CARD-09 로 나간 요청 본문. 화면이 실제로 조립한 것이다. */
let card09Bodies: Record<string, unknown>[] = []

const jsonResponse = (body: unknown) =>
  new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'content-type': 'application/json' },
  })

beforeEach(() => {
  window.scrollTo = vi.fn()
  card09Bodies = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('card-impact-summary')) {
        card09Bodies.push(JSON.parse(String(init?.body ?? '{}')))
        return jsonResponse({ status: 'AVAILABLE', summary: '요약입니다.', limitations: [] })
      }
      if (url.includes('card-effect-recommendations')) {
        return jsonResponse({ status: 'UNAVAILABLE', recommendations: [], limitations: [] })
      }
      return jsonResponse({})
    }),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.location.hash = ''
})

/** `SimWhen` 의 시작 월 칸. `aria-label` 은 `'10월 시작'` 이다. */
const startCell = (month: string, cardIndex = 0) =>
  screen.getAllByLabelText(`${month} 시작`, { selector: 'button' })[cardIndex]!

describe('비연속 실행 월이 CARD-09 까지 살아서 간다 (FR-SCN-030 · BR-047)', () => {
  // CI #203739: 여러 화면과 효과 확인을 거치는 이 시나리오가 15초를 초과했다.
  // 개별 비동기 대기와 요청 본문 검증은 유지하고, 이 흐름만 유한한 30초 상한을 둔다.
  it('10월·12월·2월을 고르면 요청에 세 달이 모두 담긴다', async () => {
    window.location.hash = 'sim-when'
    const user = userEvent.setup()
    renderApp()

    // 첫 카드의 기본 시작 월은 11월 하나다. 비연속 세 달로 바꾼다.
    await user.click(startCell('10월'))
    await user.click(startCell('12월'))
    await user.click(startCell('2월'))
    await user.click(startCell('11월'))

    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))

    // 확정한 효과가 없으면 CARD-09 를 부르지 않는다 (BR-035). 사장님이 하는 일을 그대로 밟는다.
    await confirmMergedRipples(user)
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
    await user.click(await screen.findByRole('button', { name: '요약 보기' }))

    await waitFor(() => expect(card09Bodies).toHaveLength(1))
    const body = card09Bodies[0]!

    expect(body.executionMonths).toEqual(['2026-10', '2026-12', '2027-02'])
    // 회차 길이는 실행 월 개수와 섞이지 않는다.
    expect(body.scheduleMode).toBe('USER_SELECTED')
    // 허용 월을 지어내지 않는다 — 직접 고른 카드라 빈 배열이 계약대로다.
    expect(body.allowedMonths).toEqual([])
  }, 30_000)

  /**
   * `SimWhen` 에서 시작 월을 전부 해제하면 배치는 임시 위치(`[2, 2]`)에 카드를 놓는다.
   * 그 위치는 **사장님이 고른 달이 아니다** — 확정 실행 월로 보내면 안 된다.
   */
  it('시작 월을 전부 해제하면 배치 위치를 실행 월로 보내지 않는다', async () => {
    window.location.hash = 'sim-when'
    const user = userEvent.setup()
    renderApp()

    // 첫 카드의 유일한 시작 월(11월)을 해제한다.
    await user.click(startCell('11월'))

    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await confirmMergedRipples(user)
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)

    expect(await screen.findByText(/실행 시작 월을 선택하지 않았어요/)).toBeInTheDocument()
    // 기본 예상은 멀쩡하다 — 그쪽 안내를 주면 사장님이 헛수고한다.
    expect(screen.queryByText(/기본 예상을 불러오면/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
    expect(card09Bodies).toHaveLength(0)
  })

  it('한 회차가 여러 달이어도 시작 월 하나로 나간다 — 세 회차가 아니다', async () => {
    window.location.hash = 'sim-when'
    const user = userEvent.setup()
    renderApp()

    // 11월 시작 1회차를 3달짜리로 늘린다 (11·12·1월).
    await user.click(screen.getAllByRole('button', { name: /기간 늘리기/ })[0]!)
    await user.click(screen.getAllByRole('button', { name: /기간 늘리기/ })[0]!)

    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
    await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))

    await confirmMergedRipples(user)
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
    await user.click(await screen.findByRole('button', { name: '요약 보기' }))

    await waitFor(() => expect(card09Bodies).toHaveLength(1))
    expect(card09Bodies[0]!.executionMonths).toEqual(['2026-11'])
  })
})

/**
 * `BR-047` — 기간 초과를 확인 없이 수정하지 않는다.
 *
 * <h2>어떤 조작이 이 상태를 만드는가</h2>
 * 드래그·키보드 이동은 만들 수 **없다**. `SimPlace` 의 `move` 는 카드의 **전체 구간 폭**
 * (`spans[card]` = 첫 시작월 ~ 마지막 회차 끝)을 1년 안에 가두므로, 이동해도 마지막 회차가
 * 밖으로 나갈 수 없다.
 *
 * <p>만드는 것은 **추천 배치 적용**이다. `applyRec` 은 span 을 전체 구간이 아니라 **한 회차 크기**
 * (`[m, m+len-1]`)로 바꾸고 `m` 을 `12-len` 까지 시험한다. 회차가 둘 이상이면 그 위치에서
 * 뒤쪽 회차가 1년을 넘는다. 어느 `m` 이 뽑히는지는 점수 함수가 정하므로 전체 앱 흐름으로는
 * 결정론적으로 재현할 수 없다 — 그래서 그 결과 상태를 화면에 직접 주고 확인한다.
 */
describe('회차가 1년을 넘치면 화면이 요약을 막는다 (BR-047)', () => {
  const place = (spans: Record<string, number[]>) => {
    prototypeWindow.setRippleBasis(baseline)
    return render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <prototypeWindow.SimPlace
          picked={['직원 채용']}
          spans={spans}
          plans={{ '직원 채용': { starts: [0, 6], len: 3 } }}
          autos={{}}
          amounts={{ '직원 채용': -280 }}
          recommendationContext={{ businessId: 'b1', storeId: 's1', twinVersion: 7 }}
          confirmedDirectEffects={{
            '직원 채용': { effectType: 'RECURRING_EXPENSE', direction: 'DECREASE' },
          }}
        />
      </QueryClientProvider>,
    )
  }

  it('추천이 카드를 밀어 마지막 회차가 넘치면 남은 하나만 보내지 않는다', async () => {
    const user = userEvent.setup()
    // 한 회차 크기로 9월(index 9)에 놓인 상태 — 회차 [0,6] 이 [9,15] 가 되어 뒤쪽이 넘친다.
    place({ '직원 채용': [9, 11] })
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)

    expect(await screen.findByText(/실행 회차가 1년을 벗어났어요/)).toBeInTheDocument()
    expect(screen.queryByText(/실행 시작 월을 선택하지 않았어요/)).not.toBeInTheDocument()
    expect(screen.queryByText(/기본 예상을 불러오면/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
    expect(card09Bodies).toHaveLength(0)
  })

  /* 세 사유는 사장님이 할 일이 다르므로 화면 문구도 갈라져야 한다. */
  it('기본 예상 월을 모르면 회차가 아니라 기본 예상을 가리킨다', async () => {
    const user = userEvent.setup()
    prototypeWindow.setRippleBasis(null)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <prototypeWindow.SimPlace
          picked={['직원 채용']}
          spans={{ '직원 채용': [0, 2] }}
          plans={{ '직원 채용': { starts: [0], len: 3 } }}
          autos={{}}
          amounts={{ '직원 채용': -280 }}
          recommendationContext={{ businessId: 'b1', storeId: 's1', twinVersion: 7 }}
          confirmedDirectEffects={{
            '직원 채용': { effectType: 'RECURRING_EXPENSE', direction: 'DECREASE' },
          }}
        />
      </QueryClientProvider>,
    )
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)

    expect(await screen.findByText(/기본 예상을 불러오면/)).toBeInTheDocument()
    expect(screen.queryByText(/실행 시작 월을 선택하지 않았어요/)).not.toBeInTheDocument()
    expect(screen.queryByText(/실행 회차가 1년을 벗어났어요/)).not.toBeInTheDocument()
    expect(card09Bodies).toHaveLength(0)
  })

  it('넘치지 않는 자리에서는 두 회차가 그대로 나간다 — 과잉 차단이 아니다', async () => {
    const user = userEvent.setup()
    place({ '직원 채용': [0, 8] })
    await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
    await user.click(await screen.findByRole('button', { name: '요약 보기' }))

    await waitFor(() => expect(card09Bodies).toHaveLength(1))
    expect(card09Bodies[0]!.executionMonths).toEqual(['2026-09', '2027-03'])
    expect(card09Bodies[0]!.effects).toEqual([
      expect.objectContaining({ effectRole: 'DIRECT', durationMonths: 3 }),
    ])
  })
})

it('같은 카드의 회차 겹침은 조정 안내를 표시하고 CARD-09를 호출하지 않는다', async () => {
  const user = userEvent.setup()
  prototypeWindow.setRippleBasis(baseline)
  render(
    <QueryClientProvider client={new QueryClient()}>
      <prototypeWindow.SimPlace
        picked={['광고비 집행']}
        spans={{ '광고비 집행': [1, 4] }}
        plans={{ '광고비 집행': { starts: [1, 2], len: 3 } }}
        autos={{}}
        amounts={{ '광고비 집행': -100 }}
        recommendationContext={{ businessId: 'b1', storeId: 's1', twinVersion: 7 }}
        confirmedDirectEffects={{ '광고비 집행': { effectType: 'RECURRING_EXPENSE', direction: 'DECREASE' } }}
      />
    </QueryClientProvider>,
  )
  await user.click(screen.getAllByTitle('눌러서 나비효과 고치기')[0]!)
  expect(await screen.findByText(/같은 카드의 실행 기간이 겹쳐요/)).toBeInTheDocument()
  expect(screen.getByText(/서로 다른 광고라면 별도 카드로/)).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '요약 보기' })).not.toBeInTheDocument()
  expect(card09Bodies).toHaveLength(0)
})

it('기간 선택 단계에서 겹치는 시작 달은 후보라 막지 않고 그대로 넘긴다 (BR-047)', async () => {
  const user = userEvent.setup()
  const next = vi.fn()
  render(<prototypeWindow.SimWhen
    picked={['직원 채용', '광고비 집행']}
    plans={{ '직원 채용': { starts: [1], len: 3 }, '광고비 집행': { starts: [1, 2], len: 3 } }}
    autos={{}}
    onNext={next}
  />)
  expect(screen.queryByText(/같은 카드의 실행 기간이 겹쳐요/)).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  expect(next.mock.calls[0]?.[2]).toMatchObject({ '광고비 집행': { starts: [1, 2], len: 3 } })
})
