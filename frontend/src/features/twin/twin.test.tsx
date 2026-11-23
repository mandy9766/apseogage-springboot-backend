import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth/session'
import { useSelectedBusiness } from '@/features/business'
import { setUnauthorizedRetry } from '@/shared/api/client'
import { twinApi } from './api'
import { TwinReport, TwinCalculationState } from './TwinReport'
import { useTwin } from './useTwin'
import { TwinAnalysis } from './TwinAnalysis'
import { TwinDiagnosticFlow } from './TwinDiagnostics'
import { createDraft, draftPayload } from './assumptions'
import { clearVersionCursor, versionCursor } from './selection'
import { PrototypeV7App } from '@/app/prototype/PrototypeV7App'

function TwinCalculationHarness() {
  const state = useTwin()
  return <TwinCalculationState state={state} />
}

function TwinReadinessHarness() {
  const state = useTwin()
  return <div>{state.loading ? '조회 중' : state.simulationReady ? '실행 허용' : '실행 차단'}</div>
}

const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const months = [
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
export const twinFixture = {
  ...scope,
  twinVersion: 18,
  asOf: '2026-09-16T03:00:00Z',
  baseDate: '2026-09-16',
  availability: 'INCOMPLETE',
  simulationReady: false,
  currentCash: null,
  limitations: ['CASH_INPUT_INCOMPLETE'],
  dataRange: { from: '2025-09-01', to: '2026-09-16', months: 12 },
  diagnostic: {
    analysisStart: '2025-09-01T00:00:00Z',
    analysisEnd: '2026-09-16T03:00:00Z',
    transactionCount: 125,
    recurringPatternCount: 2,
    unclassifiedCount: 3,
    actualCashIn: 100000,
    actualCashOut: null,
    actualNetCashFlow: null,
    monthlyAverageCashIn: 150000,
    monthlyAverageCashOut: null,
    eligibleMonthCount: 2,
    currentCashBalance: null,
    cashBalanceCoverage: 'INCOMPLETE',
    remainingFixedCost: null,
    taxReserve: null,
    availableCash: null,
    analyzedMonths: [
      {
        month: '2026-09',
        cashIn: 100000,
        cashOut: null,
        netCashFlow: null,
        dataStatus: 'INCOMPLETE',
      },
    ],
    completedComparisonMonths: [],
    availability: {
      actualCashFlow: 'INCOMPLETE',
      currentCashBalance: 'INCOMPLETE',
      remainingFixedCost: 'INCOMPLETE',
      taxReserve: 'INCOMPLETE',
      availableCash: 'INCOMPLETE',
    },
  },
  recurringOutflows: [],
  recurringInflows: [],
  scheduledCashflows: [],
  settlementPattern: null,
  assumptions: null,
  sourceWatermark: null,
}
export const baselineFixture = {
  ...scope,
  twinVersion: 18,
  asOf: twinFixture.asOf,
  baseDate: '2026-09-16',
  baseMonth: '2026-09',
  baselineId: 'bsl_public',
  availability: 'INCOMPLETE',
  simulationReady: false,
  summary: { endingBalance: null },
  dailyRisk: null,
  monthlyRisk: null,
  minimumReserveAmount: null,
  engineVersion: null,
  costComponents: [],
  baselineOperatingExpenseMonthly: [],
  currentMonthBasis: {
    month: '2026-09',
    monthStartBalance: null,
    actualCashIn: 100000,
    actualCashOut: null,
    expectedCashIn: null,
    expectedCashOut: null,
  },
  forecastBasis: { model: 'WEEKDAY_AVERAGE', sourceScope: 'OBSERVED', limitations: [] },
  limitations: ['CASH_INPUT_INCOMPLETE'],
  notice: '가정 기반 예상',
  monthly: months.map((month) => ({
    month,
    revenue: 1234567,
    cost: null,
    cashIn: null,
    cashOut: null,
    netCashFlow: null,
    endingBalance: null,
    dataStatus: { revenue: 'AVAILABLE', cost: 'INCOMPLETE', cash: 'INCOMPLETE' },
    confidence: 'LOW',
    assumptions: [],
  })),
}
const queued = {
  jobId: 'job_1',
  type: 'TWIN_BUILD',
  status: 'QUEUED',
  progress: null,
  phase: 'QUEUED',
  retryable: false,
  resultRef: null,
  staleTwin: false,
}
const done = { ...queued, status: 'SUCCEEDED', resultRef: { type: 'TWIN', twinVersion: 18 } }
const json = (data: unknown, status = 200) =>
  new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } })
let requests: { url: string; init?: RequestInit }[]
let route: (url: string, init?: RequestInit) => Promise<Response> | Response
function mount(ui: React.ReactNode) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  return render(<QueryClientProvider client={client}>{ui}</QueryClientProvider>)
}
beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
  requests = []
  useSession.setState({
    user: { userId: 'usr_1', nickname: '사장님', email: null },
    accessToken: 'memory-token',
  })
  useSelectedBusiness.setState({ businessId: 'biz_1' })
  setUnauthorizedRetry(null)
  route = (url) => {
    if (url.includes('/alerts'))
      return json({
        content: [],
        unreadCount: 0,
        page: { totalElements: 0, totalPages: 0, number: 0, size: 20 },
      })
    if (url === '/api/v1/businesses')
      return json({
        content: [{ businessId: 'biz_1', primaryStoreId: 'str_1', name: '가게', role: 'OWNER' }],
      })
    if (url.endsWith('/twins/build-job'))
      return json({ code: 'JOB_NOT_FOUND', message: '없음' }, 404)
    if (url.includes('/baseline?')) return json(baselineFixture)
    return json(twinFixture)
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((url, init) => {
      requests.push({ url: String(url), init })
      return route(String(url), init)
    }),
  )
  vi.stubGlobal('scrollTo', vi.fn())
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  useSession.setState({ user: null, accessToken: null })
})

describe('public partial Twin', () => {
  it('starts once from the explicit collection confirmation without opening an older result', async () => {
    const previous = route
    route = (url, init) =>
      url.endsWith('/twins/build-job')
        ? json(done)
        : init?.method === 'POST'
          ? json(queued)
          : url.endsWith('/jobs/job_1')
            ? json(queued)
            : previous(url, init)
    const onDone = vi.fn()
    mount(
      <TwinAnalysis
        startFor={{ userId: scope.userId, businessId: scope.businessId }}
        onDone={onDone}
      />,
    )
    await waitFor(() => expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(1))
    expect(onDone).not.toHaveBeenCalled()
    expect(
      await screen.findByRole('heading', { name: '분석 순서를 기다리고 있어요' }),
    ).toBeVisible()
    expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(1)
  })
  it('does not apply another business collection confirmation to the selected store', async () => {
    mount(<TwinAnalysis startFor={{ userId: scope.userId, businessId: 'biz_other' }} />)
    await waitFor(() => expect(screen.getByRole('button', { name: '분석 시작' })).toBeEnabled())
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
  })
  it.each([
    [
      {
        kinds: ['TEST_FIXTURE'],
        testDataBased: true,
        datasets: [{ datasetVersion: 'pos-v1', manifestHash: 'a'.repeat(64) }],
      },
      '확인된 자료 출처',
    ],
    [{ kinds: ['UNKNOWN'], testDataBased: false, datasets: [] }, '출처 미확인 자료'],
  ])(
    'labels persisted forecast and result without opening the assumptions dialog: %s',
    async (origin, label) => {
      const previous = route
      route = (url, init) =>
        url.includes('/baseline?')
          ? json({
              ...baselineFixture,
              forecastBasis: { ...baselineFixture.forecastBasis, dataProvenance: origin },
            })
          : previous(url, init)
      mount(<TwinCalculationHarness />)
      await waitFor(() => expect(screen.getAllByText(label).length).toBeGreaterThanOrEqual(1))
      expect(screen.queryByText(/테스트 자료 기반/)).not.toBeInTheDocument()
      expect(screen.queryByRole('dialog', { name: '기본 예상 가정 확인' })).not.toBeInTheDocument()
    },
  )
  it('connects monthly costs and comparison while keeping observed balance distinct from available cash', async () => {
    const previous = route
    route = (url, init) =>
      url.includes('/months/')
        ? json({
            twinVersion: 18,
            month: '2026-09',
            asOf: twinFixture.asOf,
            dataStatus: 'INCOMPLETE',
            page: 1,
            size: 100,
            totalElements: 2,
            totalPages: 1,
            summary: { cashIn: 2000000, cashOut: 10000, netCashFlow: 1990000, transactionCount: 2 },
            items: [
              {
                id: null,
                date: '2026-09-12',
                direction: 'OUT',
                amount: 10000,
                category: 'PAYROLL',
                displayName: null,
              },
              {
                id: 'in-1',
                date: '2026-09-10',
                direction: 'IN',
                amount: 2000000,
                category: 'SALES',
                displayName: null,
              },
            ],
          })
        : url.endsWith('/twins/current')
          ? json({
              ...twinFixture,
              scheduledCashflows: [
                {
                  scheduledCashflowId: 'future',
                  direction: 'IN',
                  category: 'SALES',
                  amount: 54321,
                  expectedAt: '2026-09-15T15:00:00Z',
                  reconciliationStatus: 'UNMATCHED',
                },
                {
                  scheduledCashflowId: 'past',
                  direction: 'IN',
                  category: 'SALES',
                  amount: 98765,
                  expectedAt: '2026-09-14T15:00:00Z',
                  reconciliationStatus: 'UNMATCHED',
                },
              ],
              diagnostic: {
                ...twinFixture.diagnostic,
                currentCashBalance: 1990032,
                monthlyAverageNetCashFlow: 366250,
                analyzedMonths: [
                  {
                    month: '2026-09',
                    cashIn: 2000000,
                    cashOut: 10000,
                    netCashFlow: 1990000,
                    dataStatus: 'INCOMPLETE',
                  },
                ],
              },
            })
          : previous(url, init)
    mount(<TwinDiagnosticFlow />)
    expect(await screen.findByRole('list', { name: '2026-09 지출 구성' })).toHaveTextContent(
      '인건비',
    )
    // 현금 행은 프로토타입처럼 만원 단위, 평균 비교는 많아요/적어요 와 색으로 (S15P21A308-492).
    const more = screen.getByText('+162만원 많아요')
    expect(more).toBeInTheDocument()
    expect(more).toHaveStyle({ color: 'var(--money-in)' })
    // 비교 기준은 기준월 앞 12개월 평균이라 달력 연도("작년")가 아닌 "최근 1년" 으로 적는다.
    expect(screen.getByText('최근 1년 평균보다')).toBeInTheDocument()
    expect(screen.getByText('최근 1년은 한 달에 37만원씩 남았어요.')).toBeInTheDocument()
    expect(screen.queryByText(/완료된 달에는 평균|보통 달/)).not.toBeInTheDocument()
    expect(screen.getByText('9월 들어온 돈')).toBeInTheDocument()
    expect(screen.getByText('200만원')).toBeInTheDocument()
    expect(screen.getByText('9월 나간 돈')).toBeInTheDocument()
    expect(screen.getByText('-1만원')).toBeInTheDocument()
    expect(screen.getByText('9월 남은 돈')).toBeInTheDocument()
    expect(screen.getByText('199만원')).toBeInTheDocument()
    // 이번 달(9월)은 프로토타입처럼 관측 그래프와 "N월 고정비 · N월 정산 입금" 카드를 두지 않고
    // "앞으로 30일" 예상과 나갈 돈·들어올 돈 카드만 둔다 (S15P21A308-492).
    expect(screen.queryByText('9월 상세 거래 내역')).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /9월 고정비|9월 정산 입금/ })).not.toBeInTheDocument()
    expect(screen.getByText('앞으로 30일, 통장에 남는 돈')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /2026-09 선택/ })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.queryByText(/^계좌 관측/)).not.toBeInTheDocument()
    // 쓸 수 있는 돈을 못 계산한 이유(세금 준비금 미확인)를 그대로 적는다.
    expect(
      screen.getByText(/세금 준비금을 아직 확인하지 않아 "지금 쓸 수 있는 돈" 은 계산하지 못했어요\. 위 금액은 남은 고정비와 세금을 빼기 전 통장 잔액이에요\./),
    ).toBeInTheDocument()
    expect(screen.getByText('현재 확인된 통장 잔액')).toBeInTheDocument()
    // 잔액(1,990,032원)과 9월 남은 돈(1,990,000원)은 다른 지표다. 차이를 "시작 잔액" 으로 계산해
    // 내보내지도, 별도 안내 줄을 붙이지도 않는다 — 잔액·거래의 계좌 범위가 다를 수 있다.
    expect(screen.queryByText(/시작 잔액|이전부터 있던 잔액/)).not.toBeInTheDocument()
    // 카드 합계와 행 금액 둘 다 부호를 붙여 표시된다. 기준일(9.16) 이전 미정산 행은 목록에 없다.
    const incoming = screen.getByRole('region', { name: '앞으로 30일 들어올 돈' })
    expect(within(incoming).getAllByText('+54,321원')).toHaveLength(2)
    expect(screen.queryByText(/98,765원/)).not.toBeInTheDocument()
    expect(within(incoming).getByText('9.16')).toBeInTheDocument()
    expect(within(incoming).getByText('오늘')).toBeInTheDocument()
    expect(within(incoming).getByText('매출')).toBeInTheDocument()
    expect(within(incoming).queryByText(/예정 금액|정산 확인/)).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '앞으로 30일 나갈 돈' })).toHaveTextContent(
      '현재 등록된 지급 예정이 없어요.',
    )
    expect(screen.queryByText('지금 마음 편히 쓸 수 있는 돈')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '예상 준비하기' }))
    expect(screen.getByRole('dialog', { name: '기본 예상 가정 확인' })).toBeInTheDocument()
  })
  it('paints the minimum reserve reference line beneath the daily area like the prototype', async () => {
    const previous = route
    route = (url, init) =>
      url.includes('/baseline?')
        ? json({
            ...baselineFixture,
            minimumReserveAmount: 2222,
            daily: Array.from({ length: 30 }, (_, i) => ({
              date: new Date(Date.UTC(2026, 8, 16 + i)).toISOString().slice(0, 10),
              startingBalance: 9000 + i * 1000,
              cashIn: 1000,
              cashOut: 0,
              endingBalance: 10000 + i * 1000,
            })),
          })
        : previous(url, init)
    mount(<TwinDiagnosticFlow />)
    const chart = await screen.findByRole('img', { name: '향후 30일 예상 잔액과 최소 유지 잔액' })
    const area = chart.querySelector('polygon')!
    const reserveLine = chart.querySelector('line')!
    // 프로토타입은 기준선을 면 아래에 그려 잔액이 기준선 위인 동안은 양 끝만 보인다 (S15P21A308-492).
    expect(reserveLine.compareDocumentPosition(area) & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0)
    expect(reserveLine.getAttribute('y1')).toBe(reserveLine.getAttribute('y2'))
    expect(reserveLine).toHaveAttribute('stroke', '#D92D20')
    // 프로토타입처럼 최저점 위 빨간 라벨과 아래 날짜 눈금만 두고, 기간·최저 잔액 문장과 상세 표는 뺐다 (S15P21A308-492).
    const label = screen.getByTestId('forecast-lowest-label')
    expect(label).toHaveTextContent('가장 적게 남는 날')
    expect(screen.getByText('지금까지의 흐름대로 흘러가면 이렇게 돼요.')).toBeVisible()
    expect(screen.queryByText(/같은 동결 입력으로 계산한 일별 예상/)).not.toBeInTheDocument()
    expect(label).toHaveTextContent('9월 16일 · 1만원')
    expect(screen.getByText('지키고 싶은 2,222원')).toBeVisible()
    for (const tick of ['9.16', '9.26', '10.5', '10.15']) expect(screen.getByText(tick)).toBeInTheDocument()
    expect(screen.queryByText('2026-09-16 ~ 2026-10-15')).not.toBeInTheDocument()
    expect(screen.queryByText(/일별 최저 잔액|최초 목표 미달|최초 현금 부족/)).not.toBeInTheDocument()
    expect(screen.queryByText('일별 상세 수치')).not.toBeInTheDocument()
    expect(screen.queryByText(/최소 유지 잔액 2,222원/)).not.toBeInTheDocument()
  })
  it.each(['initial', 'poll', 'retry'] as const)(
    'reconciles completion between the two GETs during %s without forcing readiness',
    async (phase) => {
      vi.useFakeTimers()
      versionCursor(scope, 18)
      const previous = route
      let twinReads = 0
      const mixedRead = phase === 'initial' ? 1 : 2
      route = (url, init) => {
        if (url.endsWith('/baseline/retry')) return json({ status: 'PENDING', retryable: false })
        if (url.endsWith('/twins/18')) {
          twinReads++
          const status =
            twinReads > mixedRead
              ? 'SUCCEEDED'
              : phase === 'retry' && twinReads === 1
                ? 'FAILED'
                : 'PENDING'
          return json({
            ...twinFixture,
            simulationReady: status === 'SUCCEEDED',
            calculation: { status, retryable: status === 'FAILED' },
          })
        }
        if (url.includes('/baseline?')) {
          const status =
            twinReads >= mixedRead ? 'SUCCEEDED' : phase === 'retry' ? 'FAILED' : 'PENDING'
          return json({
            ...baselineFixture,
            simulationReady: status === 'SUCCEEDED',
            calculation: { status, retryable: status === 'FAILED' },
          })
        }
        return previous(url, init)
      }
      try {
        mount(<TwinCalculationHarness />)
        for (let i = 0; i < 10; i++)
          await act(async () => {
            await vi.advanceTimersByTimeAsync(1)
          })
        if (phase === 'poll')
          await act(async () => {
            await vi.advanceTimersByTimeAsync(2001)
          })
        if (phase === 'retry') {
          fireEvent.click(screen.getByRole('button', { name: '계산 다시 시도' }))
          for (let i = 0; i < 10; i++)
            await act(async () => {
              await vi.advanceTimersByTimeAsync(1)
            })
        }
        expect(twinReads).toBe(mixedRead)
        expect(screen.getByText('계산 결과 확인 중')).toBeInTheDocument()
        expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
        expect(
          screen.queryByRole('button', { name: '시뮬레이션 돌려보기' }),
        ).not.toBeInTheDocument()
        await act(async () => {
          await vi.advanceTimersByTimeAsync(2001)
        })
        expect(screen.getByText('계산 준비 완료')).toBeInTheDocument()
        expect(
          screen.queryByRole('button', { name: '시뮬레이션 돌려보기' }),
        ).not.toBeInTheDocument()
        expect(twinReads).toBe(mixedRead + 1)
        const count = requests.length
        await act(async () => {
          await vi.advanceTimersByTimeAsync(10000)
        })
        expect(requests).toHaveLength(count)
        expect(
          requests
            .filter((r) => r.url.includes('/baseline?'))
            .every((r) => r.url.includes('twinVersion=18') && r.init?.cache === 'no-store'),
        ).toBe(true)
        expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(
          phase === 'retry' ? 1 : 0,
        )
      } finally {
        vi.useRealTimers()
      }
    },
  )
  it('opens planned cash flow registration from the 30-day forecast header', async () => {
    const onPlanned = vi.fn()
    mount(<TwinDiagnosticFlow onPlanned={onPlanned} />)
    const add = await screen.findByRole('button', { name: /예정 추가/ })
    expect(add).toBeEnabled()
    expect(add.closest('section')).toHaveTextContent('앞으로 30일, 통장에 남는 돈')
    fireEvent.click(add)
    expect(onPlanned).toHaveBeenCalled()
  })
  it.each(['PENDING', 'FAILED', undefined])('blocks automatic inputs without successful calculation: %s', async (status) => {
    const previous = route
    route = (url, init) => {
      const fields = {
        inputVersion: 3,
        simulationReady: true,
        estimationProvenance: { inputVersion: 3, origin: 'SYSTEM_ESTIMATED', evidence: [] },
        calculation: status ? { status, retryable: false } : undefined,
      }
      if (url.includes('/baseline?')) return json({ ...baselineFixture, ...fields })
      if (url.includes('/twins/')) return json({ ...twinFixture, ...fields })
      return previous(url, init)
    }
    mount(<TwinReadinessHarness />)
    await waitFor(() => expect(screen.queryByText('조회 중')).not.toBeInTheDocument())
    expect(screen.getByText('실행 차단')).toBeVisible()
    expect(requests.filter((r) => r.init?.method === 'PUT' || r.init?.method === 'POST')).toHaveLength(0)
  })
  it('bounds reconciliation of a persistently mixed completed pair to thirty refreshes', async () => {
    vi.useFakeTimers()
    versionCursor(scope, 18)
    const previous = route
    let twinReads = 0
    route = (url, init) => {
      if (url.endsWith('/twins/18')) {
        twinReads++
        return json({ ...twinFixture, calculation: { status: 'PENDING', retryable: false } })
      }
      if (url.includes('/baseline?'))
        return json({
          ...baselineFixture,
          simulationReady: true,
          calculation: { status: 'SUCCEEDED', retryable: false },
        })
      return previous(url, init)
    }
    try {
      mount(<TwinCalculationHarness />)
      for (let i = 0; i < 10; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(1)
        })
      for (let i = 0; i < 30; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(2001)
        })
      expect(twinReads).toBe(31)
      expect(screen.getByText(/계산이 지연/)).toBeInTheDocument()
      expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
      const count = requests.length
      await act(async () => {
        await vi.advanceTimersByTimeAsync(10000)
      })
      expect(requests).toHaveLength(count)
      expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(0)
    } finally {
      vi.useRealTimers()
    }
  })
  it('refreshes a timed-out calculation at its captured version and restarts bounded polling', async () => {
    vi.useFakeTimers()
    const previous = route
    let complete = false
    route = (url, init) => {
      const calculation = { status: complete ? 'SUCCEEDED' : 'PENDING', retryable: false }
      if (url.includes('/baseline?'))
        return json({ ...baselineFixture, calculation, simulationReady: complete })
      if (url.includes('/twins/'))
        return json({ ...twinFixture, calculation, simulationReady: complete })
      return previous(url, init)
    }
    try {
      mount(<TwinCalculationHarness />)
      for (let i = 0; i < 10; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(1)
        })
      expect(screen.getByText('계산 중')).toBeInTheDocument()
      for (let i = 0; i < 30; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(2001)
        })
      expect(screen.getByText(/계산이 지연/)).toBeInTheDocument()
      const count = requests.length
      await act(async () => {
        await vi.advanceTimersByTimeAsync(10000)
      })
      expect(requests).toHaveLength(count)
      expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(0)
      complete = true
      fireEvent.click(screen.getByRole('button', { name: '계산 상태 새로고침' }))
      for (let i = 0; i < 10; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(1)
        })
      expect(screen.getByText('계산 준비 완료')).toBeInTheDocument()
      expect(requests.slice(count).some((r) => r.url.endsWith('/twins/current'))).toBe(false)
      expect(requests.slice(count).every((r) => r.init?.cache === 'no-store')).toBe(true)
    } finally {
      vi.useRealTimers()
    }
  })
  it('consumes the current same-version body after polling PENDING to SUCCEEDED', async () => {
    vi.useFakeTimers()
    const previous = route
    let complete = false
    route = (url, init) => {
      const calculation = { status: complete ? 'SUCCEEDED' : 'PENDING', retryable: false }
      if (url.includes('/baseline?'))
        return json({ ...baselineFixture, calculation, simulationReady: complete })
      if (url.includes('/twins/'))
        return json({ ...twinFixture, calculation, simulationReady: complete })
      return previous(url, init)
    }
    try {
      mount(<TwinCalculationHarness />)
      for (let i = 0; i < 10; i++)
        await act(async () => {
          await vi.advanceTimersByTimeAsync(1)
        })
      expect(screen.getByText('계산 중')).toBeInTheDocument()
      complete = true
      await act(async () => {
        await vi.advanceTimersByTimeAsync(2001)
      })
      expect(screen.getByText('계산 준비 완료')).toBeInTheDocument()
      const count = requests.length
      await act(async () => {
        await vi.advanceTimersByTimeAsync(10000)
      })
      expect(requests).toHaveLength(count)
    } finally {
      vi.useRealTimers()
    }
  })
  it('discards retry acceptance after selection changes before fetching any result', async () => {
    let resolve!: (value: Response) => void
    const previous = route
    route = (url, init) =>
      url.endsWith('/baseline/retry')
        ? new Promise<Response>((r) => {
            resolve = r
          })
        : url.includes('/baseline?')
          ? json({ ...baselineFixture, calculation: { status: 'FAILED', retryable: true } })
          : previous(url, init)
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '계산 다시 시도' }))
    const count = requests.filter((r) => r.url.includes('/baseline?')).length
    act(() => useSelectedBusiness.setState({ businessId: 'biz_else' }))
    await act(async () => resolve(json({ status: 'SUCCEEDED', retryable: false })))
    expect(requests.filter((r) => r.url.includes('/baseline?'))).toHaveLength(count)
    expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
  })
  it('treats minimal retry success as acceptance and fetches the same version for actual state', async () => {
    const previous = route
    let retried = false
    route = (url, init) => {
      if (url.endsWith('/baseline/retry')) {
        retried = true
        return json({ status: 'SUCCEEDED', retryable: false })
      }
      if (url.includes('/baseline?'))
        return json({
          ...baselineFixture,
          calculation: { status: retried ? 'PENDING' : 'FAILED', retryable: !retried },
        })
      return previous(url, init)
    }
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '계산 다시 시도' }))
    expect(await screen.findByText('계산 중')).toBeInTheDocument()
    expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
    expect(
      JSON.parse(requests.find((r) => r.url.endsWith('/baseline/retry'))!.init?.body as string),
    ).toEqual({ twinVersion: 18 })
    expect(requests.at(-1)!.url).toContain('baseline?twinVersion=18')
  })
  it.each([
    ['0.1234567890123456789', '12.34567890123456789'],
    ['-0.9999999999999999999', '-99.99999999999999999'],
  ])(
    'preserves saved rate %s through real response text, reopening, and request serialization',
    async (savedRate, displayedRate) => {
      const approved = draftPayload(createDraft('2026-09-16')).baselineAssumptions
      const previous = route
      route = (url, init) => {
        if (init?.method === 'PUT')
          return json({ code: 'UNAVAILABLE', message: '입력을 유지해요' }, 500)
        if (url.endsWith('/twins/current'))
          return new Response(
            JSON.stringify({ ...twinFixture, assumptions: approved }).replace(
              '"monthlyGrowthRate":null',
              `"monthlyGrowthRate":${savedRate}`,
            ),
          )
        return previous(url, init)
      }
      mount(<TwinCalculationHarness />)
      fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
      expect(screen.getByLabelText('월 매출 성장률 (%)')).toHaveValue(displayedRate)
      fireEvent.click(screen.getByLabelText('입력한 가정을 확인했어요'))
      fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
      await screen.findByRole('alert')
      const original = requests.find((r) => r.init?.method === 'PUT')!
      expect(original.init?.body).toContain(`"monthlyGrowthRate":${savedRate}`)
      expect(original.init?.body).not.toContain('minimumReserveAmount')
      fireEvent.change(screen.getByLabelText('월 매출 성장률 (%)'), { target: { value: '12.3' } })
      fireEvent.change(screen.getByLabelText('대출 지급 확인'), { target: { value: 'NONE' } })
      fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
      await waitFor(() => expect(requests.filter((r) => r.init?.method === 'PUT')).toHaveLength(2))
      const changed = requests.filter((r) => r.init?.method === 'PUT')[1]!
      expect(changed.init?.body).toContain('"monthlyGrowthRate":0.123')
      expect(changed.init?.body).toContain('"debtPayments":"NONE"')
      expect(new Headers(changed.init?.headers).get('Idempotency-Key')).not.toBe(
        new Headers(original.init?.headers).get('Idempotency-Key'),
      )
    },
  )
  it('ignores a save success after a store switch and prevents double submission while saving', async () => {
    let resolve!: (response: Response) => void
    const previous = route
    route = (url, init) =>
      init?.method === 'PUT'
        ? new Promise<Response>((r) => {
            resolve = r
          })
        : previous(url, init)
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
    fireEvent.click(screen.getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
    expect(screen.getByRole('button', { name: '저장 중…' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: '저장 중…' }))
    expect(requests.filter((r) => r.init?.method === 'PUT')).toHaveLength(1)
    act(() => useSelectedBusiness.setState({ businessId: 'biz_else' }))
    await act(async () =>
      resolve(
        json({
          twinVersion: 19,
          assumptions: draftPayload(createDraft('2026-09-16')).baselineAssumptions,
          rerunRequired: true,
          affectedScenarioIds: null,
          calculation: { status: 'PENDING', retryable: false },
          readiness: { monthly: true, daily: true, limitations: [] },
        }),
      ),
    )
    expect(versionCursor(scope)).toBeUndefined()
    expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
    expect(requests.some((r) => r.url.includes('/twins/19'))).toBe(false)
  })
  it('retries a response-loss save with its original key and version, then selects the saved pending version', async () => {
    let saves = 0
    const previous = route
    const assumptions = draftPayload(createDraft('2026-09-16')).baselineAssumptions
    const calculation = { status: 'PENDING', retryable: false }
    route = (url, init) => {
      if (init?.method === 'PUT') {
        if (++saves === 1) return Promise.reject(new TypeError('응답 연결 끊김'))
        return json({
          twinVersion: 19,
          assumptions,
          rerunRequired: true,
          affectedScenarioIds: null,
          calculation,
          readiness: { monthly: true, daily: true, limitations: [] },
        })
      }
      if (url.endsWith('/twins/19'))
        return json({ ...twinFixture, twinVersion: 19, assumptions, calculation })
      if (url.includes('/baseline?twinVersion=19'))
        return json({ ...baselineFixture, twinVersion: 19, assumptions, calculation })
      return previous(url, init)
    }
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
    fireEvent.click(screen.getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
    expect(await screen.findByText('계산 중')).toBeInTheDocument()
    expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument()
    const puts = requests.filter((r) => r.init?.method === 'PUT')
    expect(puts[0]!.init?.body).toBe(puts[1]!.init?.body)
    expect(new Headers(puts[0]!.init?.headers).get('Idempotency-Key')).toBe(
      new Headers(puts[1]!.init?.headers).get('Idempotency-Key'),
    )
    expect(new Headers(puts[1]!.init?.headers).get('If-Match')).toBe('18')
    expect(versionCursor(scope)).toBe(19)
  })
  it('submits an existing public frozen OUT reference without deriving private identifiers', async () => {
    const reference = 'cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
    const previous = route
    route = (url, init) =>
      init?.method === 'PUT'
        ? json({ code: 'CONFLICT', message: '유지' }, 409)
        : url.endsWith('/twins/current')
          ? json({
              ...twinFixture,
              scheduledCashflows: [
                {
                  scheduledCashflowId: reference,
                  direction: 'OUT',
                  amount: 2000,
                  category: 'OTHER',
                  expectedAt: '2026-09-25T00:00:00+09:00',
                  reconciliationStatus: 'UNMATCHED',
                },
              ],
            })
          : previous(url, init)
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
    fireEvent.click(screen.getByText('추가 지급 상세 수정'))
    fireEvent.click(screen.getByRole('button', { name: '지급 일정 추가' }))
    fireEvent.change(screen.getByLabelText('지급 금액'), { target: { value: '2000' } })
    fireEvent.change(screen.getByLabelText('지급 예정일'), { target: { value: '2026-09-25' } })
    fireEvent.change(screen.getByLabelText('대체할 예정 지급'), { target: { value: reference } })
    fireEvent.click(screen.getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(screen.getByRole('button', { name: '이 조건으로 시작하기' }))
    await screen.findByRole('alert')
    expect(
      JSON.parse(requests.find((r) => r.init?.method === 'PUT')!.init?.body as string)
        .baselineAssumptions.otherPayments[0],
    ).toMatchObject({ amount: 2000, dueDate: '2026-09-25', replacesSourceKey: reference })
  })
  it('opens approved assumptions with unknown groups, keeps draft and idempotent retry after errors', async () => {
    const previous = route
    route = (url, init) =>
      init?.method === 'PUT'
        ? json({ code: 'CONFLICT', message: '저장 실패' }, 409)
        : previous(url, init)
    mount(<TwinCalculationHarness />)
    fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
    const dialog = screen.getByRole('dialog', { name: '기본 예상 가정 확인' })
    expect(within(dialog).getByLabelText('운영 비용 확인')).toHaveValue('UNKNOWN')
    fireEvent.click(within(dialog).getByText('운영비 상세 수정'))
    fireEvent.click(within(dialog).getByRole('button', { name: '운영 비용 추가' }))
    const amount = within(dialog).getByLabelText('월 고정 금액')
    expect(amount).toHaveValue('')
    fireEvent.change(amount, { target: { value: '2000' } })
    fireEvent.change(within(dialog).getByLabelText('지급일'), { target: { value: '25' } })
    fireEvent.change(within(dialog).getByLabelText('지급 월 지연'), { target: { value: '0' } })
    fireEvent.click(within(dialog).getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(within(dialog).getByRole('button', { name: '이 조건으로 시작하기' }))
    await within(dialog).findByRole('alert')
    expect(amount).toHaveValue('2000')
    fireEvent.click(within(dialog).getByRole('button', { name: '이 조건으로 시작하기' }))
    await waitFor(() => expect(requests.filter((r) => r.init?.method === 'PUT')).toHaveLength(2))
    const saves = requests.filter((r) => r.init?.method === 'PUT')
    expect(saves[0]!.init?.body).toBe(saves[1]!.init?.body)
    expect(new Headers(saves[0]!.init?.headers).get('Idempotency-Key')).toBe(
      new Headers(saves[1]!.init?.headers).get('Idempotency-Key'),
    )
    expect(new Headers(saves[1]!.init?.headers).get('If-Match')).toBe('18')
    expect(JSON.parse(saves[0]!.init?.body as string)).toMatchObject({
      userConfirmed: true,
      baselineAssumptions: {
        costs: [{ amount: 2000, paymentDay: 25, paymentMonthOffset: 0 }],
        confirmations: { debtPayments: 'UNKNOWN' },
      },
    })
  })
  it('uses no-store for changing states even when the Twin version stays the same', async () => {
    await twinApi.current(scope)
    await twinApi.baseline(scope, 18)
    expect(requests.every((r) => r.init?.cache === 'no-store')).toBe(true)
  })
  it('finds the selected store on a later business page', async () => {
    const previous = route
    route = (url, init) =>
      url === '/api/v1/businesses'
        ? json({ content: [], page: { number: 0, hasNext: true } })
        : url === '/api/v1/businesses?page=1&size=20'
          ? json({
              content: [{ businessId: 'biz_1', primaryStoreId: 'str_1' }],
              page: { number: 1, hasNext: false },
            })
          : previous(url, init)
    mount(<TwinReport />)
    expect(await screen.findByText('150,000원')).toBeInTheDocument()
  })
  it('loads the selected business from the second page before showing its Twin report', async () => {
    useSelectedBusiness.setState({ businessId: 'biz_21' })
    route = (url) => {
      if (url === '/api/v1/businesses')
        return json({
          content: Array.from({ length: 20 }, (_, index) => ({
            businessId: `biz_${index + 1}`,
            primaryStoreId: `str_${index + 1}`,
            name: `가게 ${index + 1}`,
            role: 'OWNER',
          })),
          page: { number: 0, size: 20, totalElements: 21, totalPages: 2, hasNext: true },
        })
      if (url === '/api/v1/businesses?page=1&size=20')
        return json({
          content: [
            { businessId: 'biz_21', primaryStoreId: 'str_21', name: '선택한 가게', role: 'OWNER' },
          ],
          page: { number: 1, size: 20, totalElements: 21, totalPages: 2, hasNext: false },
        })
      if (url === '/api/v1/businesses/biz_21/stores/str_21/twins/current')
        return json({ ...twinFixture, businessId: 'biz_21', storeId: 'str_21' })
      if (
        url ===
        '/api/v1/businesses/biz_21/stores/str_21/baseline?twinVersion=18&include=monthly,daily'
      )
        return json({ ...baselineFixture, businessId: 'biz_21', storeId: 'str_21' })
      return json({ code: 'NOT_FOUND', message: '다른 매장' }, 404)
    }
    mount(<TwinReport />)
    expect(await screen.findByText('150,000원')).toBeInTheDocument()
    expect(screen.queryByText('로그인하고 분석할 가게를 선택해 주세요.')).not.toBeInTheDocument()
  })
  it('renders observed report values without the removed forecast and simulation footer', async () => {
    mount(<TwinReport onReview={() => {}} />)
    expect(await screen.findByText('가게 분석 결과')).toBeInTheDocument()
    expect(await screen.findByText('150,000원')).toBeInTheDocument()
    expect(screen.getAllByText('자료 부족').length).toBeGreaterThan(0)
    expect(screen.queryByRole('button', { name: '시뮬레이션 돌려보기' })).not.toBeInTheDocument()
    expect(screen.queryByText(/^0원$/)).not.toBeInTheDocument()
    const request = requests.find((r) => r.url.endsWith('/twins/current'))!
    expect(new Headers(request.init?.headers).get('Authorization')).toBe('Bearer memory-token')
    expect(request.init?.credentials).toBe('include')
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
  })
  it.each([null, 0])('preserves valid nullable whole-won cash %s', async (value) => {
    route = () => json({ ...twinFixture, currentCash: value })
    expect((await twinApi.current(scope)).currentCash).toBe(value)
  })
  it('renders 481 net average and category costs from the public response without subtracting rounded averages', async () => {
    const previous = route
    route = (url, init) =>
      url.endsWith('/twins/current')
        ? json({
            ...twinFixture,
            diagnostic: {
              ...twinFixture.diagnostic,
              monthlyAverageCashIn: 1001,
              monthlyAverageCashOut: 801,
              monthlyAverageNetCashFlow: 199,
              monthlyAverageCashOutByCategory: [
                { category: 'UNKNOWN', monthlyAverage: 601, transactionCount: 3 },
                { category: 'PAYROLL', monthlyAverage: 200, transactionCount: 1 },
              ],
            },
          })
        : previous(url, init)
    mount(<TwinReport />)
    expect(await screen.findByText('199원')).toBeInTheDocument()
    expect(screen.getByText('미분류 601원')).toBeInTheDocument()
    expect(screen.getByText('75%')).toBeInTheDocument()
    expect(screen.getByText('들어온 돈의 60.0%')).toBeInTheDocument()
    expect(screen.queryByText('분류별 집계 미제공')).not.toBeInTheDocument()
  })
  it.each([
    [2, true],
    [0, false],
  ])('shows the recurring item row only when there are recurring items: %s', async (count, shown) => {
    const previous = route
    route = (url, init) =>
      url.endsWith('/twins/current')
        ? json({
            ...twinFixture,
            diagnostic: { ...twinFixture.diagnostic, recurringPatternCount: count },
          })
        : previous(url, init)
    mount(<TwinReport />)
    await screen.findByText('월평균 들어오는 돈')
    if (shown) {
      expect(screen.getByText('반복으로 잡힌 항목')).toBeInTheDocument()
      expect(screen.getByText(`${count}개`)).toBeInTheDocument()
    } else {
      expect(screen.queryByText('반복으로 잡힌 항목')).not.toBeInTheDocument()
      expect(screen.queryByText('저장된 반복 흐름 기준')).not.toBeInTheDocument()
      expect(screen.queryByText('0개')).not.toBeInTheDocument()
    }
  })
  it.each([{ categories: null }, { categories: [] }])(
    'distinguishes missing categories from confirmed zero outflows: $categories',
    async ({ categories }) => {
      const previous = route
      route = (url, init) =>
        url.endsWith('/twins/current')
          ? json({
              ...twinFixture,
              diagnostic: {
                ...twinFixture.diagnostic,
                monthlyAverageCashOut: categories === null ? null : 0,
                monthlyAverageNetCashFlow: categories === null ? null : 0,
                monthlyAverageCashOutByCategory: categories,
              },
            })
          : previous(url, init)
      mount(<TwinReport />)
      expect(
        await screen.findByText(
          categories === null
            ? '비용 구성을 계산할 완료 월이 없어요.'
            : '완료된 달에 나간 돈이 없어요.',
        ),
      ).toBeInTheDocument()
      if (categories !== null) expect(screen.getAllByText('0원').length).toBeGreaterThan(0)
    },
  )
  it.each([-1, 0.5, 9007199254740992])(
    'rejects invalid 481 category amounts %s',
    async (amount) => {
      route = () =>
        json({
          ...twinFixture,
          diagnostic: {
            ...twinFixture.diagnostic,
            monthlyAverageCashOutByCategory: [
              { category: 'PAYROLL', monthlyAverage: amount, transactionCount: 1 },
            ],
          },
        })
      await expect(twinApi.current(scope)).rejects.toThrow()
    },
  )
  // 엔진 예정 항목(S15P21A308-493): 필드가 없는 이전 응답은 그대로 읽고, 금액은 양의 안전 정수만 받는다.
  it('reads an older twin without upcoming estimated cashflows and a valid list as is', async () => {
    route = () => json(twinFixture)
    expect((await twinApi.current(scope)).upcomingEstimatedCashflows).toBeUndefined()
    const upcoming = [
      { date: '2026-10-20', direction: 'OUT', amount: 1125000, kind: 'LOAN_REPAYMENT', label: '대출 상환' },
    ]
    route = () => json({ ...twinFixture, upcomingEstimatedCashflows: upcoming })
    expect((await twinApi.current(scope)).upcomingEstimatedCashflows).toEqual(upcoming)
  })
  it.each([0, -1, 0.5, Number.MAX_SAFE_INTEGER + 1, '1000'])(
    'rejects upcoming estimated amount %s',
    async (amount) => {
      route = () =>
        json({
          ...twinFixture,
          upcomingEstimatedCashflows: [
            { date: '2026-10-20', direction: 'OUT', amount, kind: 'LOAN_REPAYMENT', label: '대출 상환' },
          ],
        })
      await expect(twinApi.current(scope)).rejects.toThrow('예정 항목')
    },
  )
  it.each([0.5, Infinity, Number.MAX_SAFE_INTEGER + 1, '1000', undefined])(
    'rejects malformed money %s',
    async (value) => {
      route = () =>
        value === Infinity
          ? new Response(
              JSON.stringify(twinFixture).replace('"currentCash":null', '"currentCash":1e400'),
              { status: 200 },
            )
          : json({ ...twinFixture, currentCash: value })
      await expect(twinApi.current(scope)).rejects.toThrow()
    },
  )
  it.each([401, 404, 503])('never replaces HTTP %i with demo', async (status) => {
    const previous = route
    route = (url, init) =>
      url === '/api/v1/businesses'
        ? previous(url, init)
        : json({ code: 'READ_ERROR', message: '읽기 실패' }, status)
    mount(<TwinReport />)
    expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못')
    expect(screen.queryByText('1,234,567원')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '시뮬레이션 돌려보기' })).not.toBeInTheDocument()
  })
  it('does not create on mount; repeats uncertain intake with the same UUID after reload', async () => {
    const previous = route
    route = (url, init) =>
      init?.method === 'POST' ? Promise.reject(new TypeError('network')) : previous(url, init)
    const first = mount(<TwinAnalysis />)
    const start = await screen.findByRole('button', { name: '분석 시작' })
    await waitFor(() => expect(start).toBeEnabled())
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
    fireEvent.click(start)
    await screen.findByRole('alert')
    const key = new Headers(requests.find((r) => r.init?.method === 'POST')!.init?.headers).get(
      'Idempotency-Key',
    )
    expect(key).toMatch(/^[0-9a-f-]{36}$/)
    first.unmount()
    mount(<TwinAnalysis />)
    const retry = await screen.findByRole('button', { name: '분석 시작' })
    await waitFor(() => expect(retry).toBeEnabled())
    fireEvent.click(retry)
    await waitFor(() => expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(2))
    expect(
      new Headers(requests.filter((r) => r.init?.method === 'POST')[1]!.init?.headers).get(
        'Idempotency-Key',
      ),
    ).toBe(key)
    expect(JSON.stringify(Object.values(sessionStorage))).not.toContain('memory-token')
  })
  it('restores latest server job and resolves the exact completed version', async () => {
    const previous = route
    route = (url, init) => (url.endsWith('/twins/build-job') ? json(done) : previous(url, init))
    const onDone = vi.fn()
    mount(<TwinAnalysis onDone={onDone} />)
    await waitFor(() => expect(onDone).toHaveBeenCalledWith(18))
    cleanup()
    mount(<TwinReport />)
    await screen.findByText('150,000원')
    expect(requests.some((r) => r.url.endsWith('/twins/18'))).toBe(true)
    expect(requests.some((r) => r.url.includes('baseline?twinVersion=18'))).toBe(true)
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
  })
  it('retains an uncertain rebuild reason and key after returning to analysis', async () => {
    const previous = route
    route = (url, init) =>
      init?.method === 'POST'
        ? Promise.reject(new TypeError('response lost'))
        : url.endsWith('/twins/build-job')
          ? json(done)
          : previous(url, init)
    const first = mount(<TwinAnalysis />)
    fireEvent.click(await screen.findByRole('button', { name: '현재 자료로 새 분석 시작' }))
    await screen.findByRole('alert')
    first.unmount()
    mount(<TwinAnalysis />)
    fireEvent.click(await screen.findByRole('button', { name: '현재 자료로 새 분석 시작' }))
    await screen.findByRole('alert')
    const posts = requests.filter((r) => r.init?.method === 'POST')
    expect(posts).toHaveLength(2)
    expect(JSON.parse(String(posts[0]!.init?.body))).toEqual({ reason: 'USER_CONFIRMATION' })
    expect(posts[1]!.init?.body).toBe(posts[0]!.init?.body)
    expect(new Headers(posts[1]!.init?.headers).get('Idempotency-Key')).toBe(
      new Headers(posts[0]!.init?.headers).get('Idempotency-Key'),
    )
  })
  it('offers an explicit new analysis after completed work without automatically rebuilding', async () => {
    const previous = route
    route = (url, init) => (url.endsWith('/twins/build-job') ? json(done) : previous(url, init))
    mount(<TwinAnalysis />)
    const rebuild = await screen.findByRole('button', { name: '현재 자료로 새 분석 시작' })
    expect(rebuild).toBeEnabled()
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
    fireEvent.click(rebuild)
    await waitFor(() => expect(requests.filter((r) => r.init?.method === 'POST')).toHaveLength(1))
    expect(JSON.parse(String(requests.find((r) => r.init?.method === 'POST')!.init?.body))).toEqual(
      { reason: 'USER_CONFIRMATION' },
    )
    expect(
      new Headers(requests.find((r) => r.init?.method === 'POST')!.init?.headers).get(
        'Idempotency-Key',
      ),
    ).toMatch(/^[0-9a-f-]{36}$/)
  })
  it('a timeout is a read error and never job FAILED', async () => {
    const previous = route
    route = (url, init) =>
      url.endsWith('/twins/build-job')
        ? Promise.reject(new DOMException('timeout', 'TimeoutError'))
        : previous(url, init)
    mount(<TwinAnalysis />)
    expect(await screen.findByRole('alert')).toHaveTextContent('분석이 실패한 것은 아니에요')
    expect(screen.queryByRole('button', { name: '분석 다시 시도' })).not.toBeInTheDocument()
  })
  it.each(['sim-when', 'sim-type', 'sim-place'])(
    'offers draft creation without a preparation gate on direct route #%s',
    async (view) => {
      const previous = route
      route = (url, init) => url.includes('?status=DRAFT')
        ? json({content:[],page:{totalElements:0,totalPages:0}})
        : previous(url, init)
      window.history.replaceState(null, '', `/#${view}`)
      mount(<PrototypeV7App />)
      expect(await screen.findByRole('button', { name: '계획 시작' })).toBeEnabled()
      expect(screen.queryByText('시뮬레이션 준비하기')).not.toBeInTheDocument()
      expect(screen.queryByRole('button', {name:'가정 확인하고 준비하기'})).not.toBeInTheDocument()
      expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
    },
  )
  // 요약 리포트·돈 흐름 문장은 Twin 숫자로 화면이 쓴다 — AI 요약 API 를 부르지 않는다
  // (Spec 2026-09-28-demo-summary-and-anomaly-chart 1·2). 서버가 답을 줘도 그 문장을 붙이지 않는다.
  it('does not call or show the AI summary in the report and money flow', async () => {
    const previous = route
    const summary = (month: string, headline: string) => ({
      month,
      summaryStatus: 'VERIFIED',
      headline,
      body: [`${headline} 본문`],
      metrics: [],
      basis: {
        twinVersion: 18,
        asOf: '2026-09-16T12:00:00+09:00',
        sourceSyncedAt: '2026-09-16T12:00:00+09:00',
        stale: false,
      },
      coverage: { unclassifiedTransactionCount: 0, unmatchedSettlementCount: 0 },
      limitations: [],
      notice: null,
      verification: { checkedFigures: 1, mismatchCount: 0 },
    })
    route = (url, init) =>
      url.includes('/diagnostics/summary?period=YEAR')
        ? json(summary('2026-09', '최근 1년 동안 돈이 남았어요.'))
        : url.includes('/diagnostics/summary?month=2026-09&period=MONTH')
          ? json(summary('2026-09', '9월은 들어온 돈이 확인됐어요.'))
          : previous(url, init)
    window.history.replaceState(null, '', '/#first')
    mount(<PrototypeV7App />)
    expect(await screen.findByText('최근 1년 현금흐름 요약')).toBeVisible()
    expect(screen.queryByText('최근 1년 동안 돈이 남았어요.')).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '한 줄 진단' })).not.toBeInTheDocument()
    expect(screen.getByText('2025-09-01 ~ 2026-09-16')).toBeVisible()
    expect(screen.queryByText('분석 기간에 오간 돈')).not.toBeInTheDocument()
    // 1년 합계는 억·만원으로 적는다.
    expect(screen.getAllByText('10만원').length).toBeGreaterThan(0)
    fireEvent.click(screen.getByRole('button', { name: '돈 흐름' }))
    expect(await screen.findByText('앞으로 30일, 통장에 남는 돈')).toBeVisible()
    // 정적 제목은 두지 않는다.
    expect(screen.queryByText('9월은 들어온 돈이 확인됐어요.')).not.toBeInTheDocument()
    expect(
      screen.queryByText(/9월 상세 거래 내역|9월 현금흐름 요약|2026년 9월 분석 요약/),
    ).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '한 줄 진단' })).not.toBeInTheDocument()
    expect(screen.queryByText('가게의 진단 요약을 불러오고 있어요.')).not.toBeInTheDocument()
    expect(requests.filter((r) => r.url.includes('/diagnostics/summary'))).toHaveLength(0)
    expect(screen.queryByText('15,300,000원')).not.toBeInTheDocument()
    expect(screen.queryByText(/아래 돈 흐름·매출 차트는 화면 확인용 예시/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '평소와 다른 점' })).toBeEnabled()
  })
  it('keeps the live dashboard from presenting a sample ACTIVE plan', async () => {
    window.history.replaceState(null, '', '/#dash-plan')
    mount(<PrototypeV7App />)
    expect(await screen.findByText('현재 적용 계획을 불러오지 못했어요.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '다른 계획 만들기' })).toBeEnabled()
    expect(
      screen.queryByText('앞으로 1년, 돈이 모자라는 달 없이 버틸 수 있어요.'),
    ).not.toBeInTheDocument()
  })
  it('does not let a previous store response replace a newly selected scope', async () => {
    let resolveOld!: (r: Response) => void
    const previous = route
    route = (url, init) => {
      if (url === '/api/v1/businesses')
        return json({
          content: [
            { businessId: 'biz_1', primaryStoreId: 'str_1' },
            { businessId: 'biz_2', primaryStoreId: 'str_2' },
          ],
        })
      if (url.includes('biz_1/stores/str_1/twins/current'))
        return new Promise((r) => {
          resolveOld = r
        })
      if (url.includes('biz_2/stores/str_2/twins/current'))
        return json({
          ...twinFixture,
          businessId: 'biz_2',
          storeId: 'str_2',
          diagnostic: { ...twinFixture.diagnostic, monthlyAverageCashIn: 888888 },
        })
      if (url.includes('biz_2/stores/str_2/baseline'))
        return json({ ...baselineFixture, businessId: 'biz_2', storeId: 'str_2' })
      return previous(url, init)
    }
    mount(<TwinReport />)
    await waitFor(() => expect(resolveOld).toBeDefined())
    act(() => useSelectedBusiness.setState({ businessId: 'biz_2' }))
    expect(await screen.findByText('888,888원')).toBeInTheDocument()
    resolveOld(json(twinFixture))
    await waitFor(() => expect(screen.queryByText('150,000원')).not.toBeInTheDocument())
  })
  it('provides real transaction review for unconfirmed candidates without claiming a network failure', async () => {
    const previous = route
    route = (url, init) =>
      init?.method === 'POST'
        ? json({ code: 'UNCONFIRMED_CANDIDATES_EXIST', message: '확인 필요' }, 422)
        : previous(url, init)
    const onReview = vi.fn()
    mount(<TwinAnalysis onReview={onReview} />)
    const start = await screen.findByRole('button', { name: '분석 시작' })
    await waitFor(() => expect(start).toBeEnabled())
    fireEvent.click(start)
    expect(await screen.findByRole('alert')).toHaveTextContent('반복 거래 후보')
    fireEvent.click(screen.getByRole('button', { name: '거래 확인하러 가기' }))
    expect(onReview).toHaveBeenCalledOnce()
  })
  it('restores an already-running job after an intake conflict', async () => {
    const previous = route
    let accepted = false
    route = (url, init) => {
      if (init?.method === 'POST') {
        accepted = true
        return json({ code: 'TWIN_BUILD_ALREADY_RUNNING', message: '진행 중' }, 409)
      }
      if (accepted && url.endsWith('/twins/build-job')) return json(queued)
      return previous(url, init)
    }
    mount(<TwinAnalysis />)
    const start = await screen.findByRole('button', { name: '분석 시작' })
    await waitFor(() => expect(start).toBeEnabled())
    fireEvent.click(start)
    expect(await screen.findByRole('alert')).toHaveTextContent('진행 중인 분석')
    fireEvent.click(screen.getByRole('button', { name: '진행 중인 분석 확인' }))
    expect(
      await screen.findByRole('heading', { name: '분석 순서를 기다리고 있어요' }),
    ).toBeInTheDocument()
  })
  it('server latest restoration supersedes an old local terminal cursor', async () => {
    sessionStorage.setItem(
      'apseogage:job-cursor:v1:["usr_1","biz_1","str_1","INITIAL_SYNC","manual-twin-build"]',
      JSON.stringify({ jobId: 'job_old' }),
    )
    const previous = route
    route = (url, init) =>
      url.endsWith('/twins/build-job')
        ? json({ ...queued, jobId: 'job_new' })
        : url.endsWith('/jobs/job_old')
          ? json({ ...done, jobId: 'job_old' })
          : previous(url, init)
    mount(<TwinAnalysis />)
    expect(
      await screen.findByRole('heading', { name: '분석 순서를 기다리고 있어요' }),
    ).toBeInTheDocument()
    expect(requests.some((r) => r.url.endsWith('/jobs/job_old'))).toBe(false)
  })
  // 저장된 자료 분석에는 단계별 상태가 없다. 없는 것을 "확인 전" 여섯 줄로 세우지 않는다.
  it('로그인 전에는 단계 목록을 세우지 않고 접수도 하지 않는다', () => {
    useSession.setState({ user: null, accessToken: null })
    mount(<TwinAnalysis />)
    expect(screen.queryAllByRole('listitem')).toHaveLength(0)
    expect(screen.getByText(/로그인하고 분석할 가게를 선택해 주세요/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '분석 시작' })).not.toBeInTheDocument()
    expect(requests).toHaveLength(0)
  })
  it('removes the report caption, forecast details, calculation tools and bottom navigation', async () => {
    mount(<TwinReport onSimulate={() => {}} onDash={() => {}} />)
    await screen.findByText('150,000원')
    expect(screen.queryByRole('button', { name: '가정 확인·수정' })).not.toBeInTheDocument()
    expect(screen.queryByText('계산 상태·자료 범위')).not.toBeInTheDocument()
    expect(screen.queryByText(/저장된 계좌 관측 자료의 요약/)).not.toBeInTheDocument()
    expect(screen.queryByText('12개월 예상 매출과 자료 범위')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '내 가게 진단 보기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '시뮬레이션 돌려보기' })).not.toBeInTheDocument()
  })
  it.each([401, 404, 503])(
    'the actual direct editor route remains closed on HTTP %i',
    async (status) => {
      const previous = route
      route = (url, init) =>
        url.includes('/twins/')
          ? json({ code: 'UNAVAILABLE', message: '조회 실패' }, status)
          : previous(url, init)
      window.history.replaceState(null, '', '/#sim-place')
      mount(<PrototypeV7App />)
      expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못')
      expect(screen.queryByText('카드를 옮기며 1년을 맞춰보세요')).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: '결과 예시 보기' })).not.toBeInTheDocument()
    },
  )
  it('keeps history readable with a usable simulation preparation entry', async () => {
    const previous = route
    route = (url, init) =>
      url.includes('/scenarios?status=')
        ? json({ content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0 } })
        : previous(url, init)
    window.history.replaceState(null, '', '/#saved')
    mount(<PrototypeV7App />)
    expect(
      await screen.findByRole('heading', { name: '아직 저장한 계획이 없어요', level: 1 }),
    ).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /새 시뮬레이션 시작하기/ }))
    expect(await screen.findByRole('button', { name: /시뮬레이션 시작하기/ })).toBeVisible()
    expect(screen.queryByText('새 시뮬레이션 만들기에서 필요한 가정을 확인할 수 있어요. 저장된 히스토리는 계속 확인할 수 있어요.')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
    await waitFor(() => expect(window.location.hash).toBe('#sim-pick'))
    expect(screen.queryByText('시뮬레이션 준비하기')).not.toBeInTheDocument()
    expect(requests.some((r) => r.init?.method === 'POST')).toBe(false)
  })
  it('does not block the real alerts tab while Twin retrieval fails', async () => {
    const previous = route
    route = (url, init) =>
      url.includes('/twins/')
        ? json({ code: 'TWIN_NOT_FOUND', message: '없음' }, 404)
        : previous(url, init)
    window.history.replaceState(null, '', '/#first')
    mount(<PrototypeV7App />)
    expect(await screen.findByRole('button', { name: '분석 다시 확인' })).toBeEnabled()
    fireEvent.click(screen.getByRole('button', { name: '평소와 다른 점' }))
    expect(await screen.findByText('새로 확인할 알림이 없어요.')).toBeInTheDocument()
    expect(screen.queryByText('시뮬레이션을 준비하고 있어요')).not.toBeInTheDocument()
  })
  it('keeps a failed-job retry UUID through a transient failure and reload', async () => {
    const failed = {
      ...queued,
      status: 'FAILED',
      retryable: true,
      error: { code: 'TWIN_BUILD_FAILED', message: '분석 실패' },
    }
    const previous = route
    route = (url, init) =>
      url.endsWith('/retry')
        ? json({ code: 'SERVICE_UNAVAILABLE', message: '잠시 후 확인' }, 503)
        : url.endsWith('/twins/build-job') || url.endsWith('/jobs/job_1')
          ? json(failed)
          : previous(url, init)
    const first = mount(<TwinAnalysis />)
    const retry = await screen.findByRole('button', { name: '분석 다시 시도' })
    await waitFor(() => expect(retry).toBeEnabled())
    fireEvent.click(retry)
    await screen.findByRole('alert')
    const key = new Headers(requests.find((r) => r.url.endsWith('/retry'))!.init?.headers).get(
      'Idempotency-Key',
    )
    first.unmount()
    mount(<TwinAnalysis />)
    const next = await screen.findByRole('button', { name: '분석 다시 시도' })
    await waitFor(() => expect(next).toBeEnabled())
    fireEvent.click(next)
    await waitFor(() => expect(requests.filter((r) => r.url.endsWith('/retry'))).toHaveLength(2))
    expect(
      new Headers(requests.filter((r) => r.url.endsWith('/retry'))[1]!.init?.headers).get(
        'Idempotency-Key',
      ),
    ).toBe(key)
  })
  it('rejects unsafe baseline cash without substituting a rounded number', async () => {
    route = () =>
      json({
        ...baselineFixture,
        monthly: baselineFixture.monthly.map((m, i) =>
          i === 0 ? { ...m, cashIn: 9007199254740992 } : m,
        ),
      })
    await expect(twinApi.baseline(scope, 18)).rejects.toThrow('올바른 금액')
  })
  it('keeps the completed version in memory if identifier storage is denied', async () => {
    const previous = route
    route = (url, init) => (url.endsWith('/twins/build-job') ? json(done) : previous(url, init))
    const storage = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('denied')
    })
    try {
      // 끝난 분석은 스스로 결과로 넘어간다. 그 이동을 기다린 뒤에 화면을 내린다.
      const moved = vi.fn()
      const first = mount(<TwinAnalysis onDone={moved} />)
      await waitFor(() => expect(moved).toHaveBeenCalledWith(18), { timeout: 3000 })
      first.unmount()
      mount(<TwinReport />)
      await screen.findByText('150,000원')
      expect(requests.some((r) => r.url.endsWith('/twins/18'))).toBe(true)
      expect(requests.some((r) => r.url.endsWith('/twins/current'))).toBe(false)
    } finally {
      storage.mockRestore()
    }
  })

  describe('I1 live monthly detail boundary', () => {
    it('navigates with the clicked observed month and loaded Twin version, including after reload', async () => {
      const previous = route
      route = (url, init) => {
        if (url.includes('/months/2026-08'))
          return json({
            twinVersion: 18,
            month: '2026-08',
            asOf: twinFixture.asOf,
            dataStatus: 'INCOMPLETE',
            summary: { cashIn: 9000, cashOut: 2000, netCashFlow: 7000, transactionCount: 1 },
            page: 1,
            size: 8,
            totalElements: 1,
            totalPages: 1,
            items: [
              {
                id: null,
                date: '2026-08-12',
                direction: 'IN',
                amount: 9000,
                category: null,
                displayName: null,
              },
            ],
          })
        if (url.endsWith('/twins/current'))
          return json({
            ...twinFixture,
            diagnostic: {
              ...twinFixture.diagnostic,
              analyzedMonths: [
                {
                  month: '2026-08',
                  cashIn: 9000,
                  cashOut: 2000,
                  netCashFlow: 7000,
                  dataStatus: 'INCOMPLETE',
                },
                ...twinFixture.diagnostic.analyzedMonths,
              ],
            },
          })
        return previous(url, init)
      }
      window.history.replaceState(null, '', '/#first')
      const first = mount(<PrototypeV7App />)
      fireEvent.click(await screen.findByRole('button', { name: '2026-08 돈 흐름 보기' }))
      expect(screen.getByRole('button', { name: /2026-08 선택/ })).toHaveAttribute(
        'aria-pressed',
        'true',
      )
      // 돈 흐름 탭에서 달을 고르면 주소에 남긴다 — 새로 고침이나 뒤로 가기에도 같은 달이 열린다 (S15P21A308-492).
      expect(window.location.hash).toBe('#first')
      fireEvent.click(screen.getByRole('button', { name: '자세히 확인하기' }))
      expect(await screen.findByRole('heading', { name: '2026-08 거래 내역' })).toBeInTheDocument()
      expect(await screen.findByText('표시명 미제공')).toBeInTheDocument()
      expect(window.location.hash).toContain('version=18&month=2026-08')
      // 돌아가기는 보던 달(8월)로 돌아온다. 이전에는 #first-flow 로만 가서 늘 마지막 달이 열렸다.
      fireEvent.click(screen.getByRole('button', { name: /돌아가기/ }))
      expect(window.location.hash).toBe('#first-flow?month=2026-08')
      expect(await screen.findByRole('button', { name: /2026-08 선택/ })).toHaveAttribute(
        'aria-pressed',
        'true',
      )
      expect(screen.getByText('8월 상세 거래 내역')).toBeVisible()
      // 돈 흐름 탭 주소에서 달을 다시 고르면 주소도 그 달로 바뀐다.
      fireEvent.click(screen.getByRole('button', { name: /2026-08 선택/ }))
      expect(window.location.hash).toBe('#first-flow?month=2026-08')
      fireEvent.click(screen.getByRole('button', { name: '자세히 확인하기' }))
      expect(await screen.findByRole('heading', { name: '2026-08 거래 내역' })).toBeInTheDocument()
      first.unmount()
      mount(<PrototypeV7App />)
      expect(await screen.findByText('표시명 미제공')).toBeInTheDocument()
      expect(
        requests
          .filter((r) => r.url.includes('/months/'))
          .every((r) => r.url.includes('/twins/18/months/2026-08')),
      ).toBe(true)
    })
    async function openFlow(state: 'partial' | 'failure' | 'no-session') {
      if (state === 'no-session') useSession.setState({ user: null, accessToken: null })
      if (state === 'failure') {
        const previous = route
        route = (url, init) =>
          url.includes('/twins/')
            ? json({ code: 'SERVICE_UNAVAILABLE', message: '조회 실패' }, 503)
            : previous(url, init)
      }
      window.history.replaceState(null, '', '/#first-flow')
      mount(<PrototypeV7App />)
      if (state === 'partial') await screen.findByRole('button', { name: '2026-09 선택' })
      if (state === 'failure') await screen.findByRole('button', { name: '분석 다시 확인' })
      if (state === 'no-session') await screen.findByText('로그인하고 분석할 가게를 선택해 주세요.')
    }

    it.each(['failure', 'no-session'] as const)(
      'disables live detail after %s without replacing it with sample rows',
      async (state) => {
        await openFlow(state)
        expect(screen.queryByRole('button', { name: '자세히 확인하기' })).not.toBeInTheDocument()
        expect(window.location.hash).toBe('#first-flow')
        expect(screen.queryByText('신한카드 정산')).not.toBeInTheDocument()
        expect(screen.queryByText('15,300,000원')).not.toBeInTheDocument()
      },
    )

    it.each(['partial', 'failure', 'no-session'] as const)(
      'guards a direct monthly detail address after %s and retains return navigation',
      async (state) => {
        await openFlow(state)
        act(() => {
          window.history.replaceState(null, '', '/#month-detail')
          window.dispatchEvent(new HashChangeEvent('hashchange'))
        })
        expect(await screen.findByText('이번 달 거래 내역')).toBeInTheDocument()
        expect(screen.getByText(/진단에서 월을 다시 선택/)).toBeInTheDocument()
        expect(screen.getAllByText('자료 부족')).toHaveLength(4)
        for (const label of ['날짜', '내역', '분류', '금액'])
          expect(screen.getByText(label)).toBeInTheDocument()
        expect(screen.getByRole('button', { name: '전체' })).toBeDisabled()
        expect(screen.queryByRole('button', { name: '수정' })).not.toBeInTheDocument()
        expect(screen.queryByText('신한카드 정산')).not.toBeInTheDocument()
        expect(screen.queryByText('15,300,000원')).not.toBeInTheDocument()
        expect(screen.queryByText('8,330,000원')).not.toBeInTheDocument()
        expect(screen.queryByText('6,970,000원')).not.toBeInTheDocument()
        fireEvent.click(screen.getByRole('button', { name: /돌아가기/ }))
        expect(window.location.hash).toBe('#first-flow')
        if (state !== 'partial')
          expect(screen.queryByRole('button', { name: '자세히 확인하기' })).not.toBeInTheDocument()
      },
    )
  })
})

/**
 * 낡은 Twin 버전에 갇히지 않는다 (FR-TWIN-003 · FR-TWIN-004).
 *
 * 2026-09-22 운영: 분석 결과 버전(6)이 고정된 채 최신이 8 이 되어, 가정을 확인해도 화면이
 * 계속 "확인하라" 로 되돌아갔다. 저장은 `If-Match: 6` 으로 `409 VERSION_CONFLICT` 를 받았고
 * 사장님이 개발자도구로 `sessionStorage` 를 손으로 지워야 했다 —
 * Spec `docs/specs/2026-09-22-stale-twin-version-recovery.md`.
 */
describe('낡은 Twin 버전 복구', () => {
  const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
  const pinTo = (version: number) => {
    clearVersionCursor(scope)
    versionCursor(scope, version)
  }
  const conflict = (code: string) => {
    const previous = route
    route = (url, init) =>
      init?.method === 'PUT' ? json({ code, message: '충돌' }, 409) : previous(url, init)
  }
  // 가정 확인 버튼은 TwinCalculationState 에 있다. 86ba140a 가 그것을 TwinReport 에서
  // 분리하면서 화면 조립이 바뀌었다 — 이 파일의 다른 테스트와 같은 하네스를 쓴다.
  const openDialog = async () => {
    fireEvent.click(await screen.findByRole('button', { name: '가정 확인·수정' }))
    return screen.getByRole('dialog', { name: '기본 예상 가정 확인' })
  }

  it('특정 버전에 고정돼 있으면 그 사실과 빠져나올 길을 보여준다', async () => {
    pinTo(18)
    mount(<TwinReport />)

    // 버전 번호 대신 그 분석의 기준 날짜로 말한다 (asOf 2026-09-16T03:00Z = KST 9월 16일).
    expect(await screen.findByText(/9월 16일 분석 기준이에요\./)).toBeInTheDocument()
    expect(screen.queryByText(/Twin/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '최신 기준으로 보기' })).toBeInTheDocument()
  })

  it('고정이 없으면 그 안내를 띄우지 않는다', async () => {
    clearVersionCursor(scope)
    mount(<TwinReport />)

    await screen.findByText('월평균 들어오는 돈')
    expect(screen.queryByText(/분석 기준이에요/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '최신 기준으로 보기' })).not.toBeInTheDocument()
  })

  /** 고정된 동안 twins/current 를 부르지 않는 계약은 유지한다 — 누른 뒤에야 최신을 읽는다. */
  it('최신 기준으로 보기를 누르면 고정이 풀리고 현재 버전을 읽는다', async () => {
    pinTo(18)
    mount(<TwinReport />)
    fireEvent.click(await screen.findByRole('button', { name: '최신 기준으로 보기' }))

    await waitFor(() => expect(requests.some((r) => r.url.endsWith('/twins/current'))).toBe(true))
    expect(versionCursor(scope)).toBeUndefined()
  })

  it('저장이 VERSION_CONFLICT 면 고정을 놓고 최신 기준으로 다시 불러온다', async () => {
    pinTo(18)
    conflict('VERSION_CONFLICT')
    mount(<TwinCalculationHarness />)
    const dialog = await openDialog()

    fireEvent.click(within(dialog).getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(within(dialog).getByRole('button', { name: '이 조건으로 시작하기' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(
      '최신 기준으로 다시 불러왔어요',
    )
    expect(versionCursor(scope)).toBeUndefined()
    await waitFor(() => expect(requests.some((r) => r.url.endsWith('/twins/current'))).toBe(true))
  })

  /** 낡은 기준에서 만든 값을 새 기준에 자동으로 밀어 넣으면 사용자가 못 본 변화를 승인하게 된다. */
  it('VERSION_CONFLICT 뒤에 저장을 자동으로 다시 보내지 않는다', async () => {
    pinTo(18)
    conflict('VERSION_CONFLICT')
    mount(<TwinCalculationHarness />)
    const dialog = await openDialog()

    fireEvent.click(within(dialog).getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(within(dialog).getByRole('button', { name: '이 조건으로 시작하기' }))
    await within(dialog).findByRole('alert')
    await waitFor(() => expect(requests.some((r) => r.url.endsWith('/twins/current'))).toBe(true))

    expect(requests.filter((r) => r.init?.method === 'PUT')).toHaveLength(1)
  })

  it('VERSION_CONFLICT 뒤에도 입력값이 남아 있다', async () => {
    pinTo(18)
    conflict('VERSION_CONFLICT')
    mount(<TwinCalculationHarness />)
    const dialog = await openDialog()
    fireEvent.click(within(dialog).getByRole('button', { name: '운영 비용 추가' }))
    const amount = within(dialog).getByLabelText('월 고정 금액')
    fireEvent.change(amount, { target: { value: '2000' } })

    fireEvent.click(within(dialog).getByLabelText('입력한 가정을 확인했어요'))
    fireEvent.click(within(dialog).getByRole('button', { name: '이 조건으로 시작하기' }))
    await within(dialog).findByRole('alert')

    expect(amount).toHaveValue('2000')
  })
})

it('waits for final collection before submitting the analysis job', async () => {
  const previous=route
  let release!: (r:Response)=>void
  const source={dataSourceId:'ds_final',type:'BANK_ACCOUNT',status:'CONNECTED',adapterMode:'REAL',displayName:'은행',collectionGaps:[],transactionCount:0,recentSyncJobs:[]}
  route=(url,init)=>{
    if(url.endsWith('/data-sources')) return json({sources:[source]})
    if(url.endsWith('/data-sources/ds_final'))return json(source)
    if(url.endsWith('/sync-jobs'))return json({jobId:'job_collect',status:'QUEUED'})
    if(url.endsWith('/sync-jobs/job_collect'))return new Promise<Response>(resolve=>{release=resolve})
    return previous(url,init)
  }
  mount(<TwinAnalysis startFor={{userId:scope.userId,businessId:scope.businessId,collectionRequestId:'final-click'}} />)
  await waitFor(()=>expect(release).toBeTypeOf('function'))
  expect(requests.filter(r=>r.init?.method==='POST').map(r=>r.url)).toEqual([expect.stringContaining('/sync-jobs')])
  await act(async()=>release(json({jobId:'job_collect',requestedJobId:'job_collect',type:'INITIAL_SYNC',status:'SUCCEEDED',partial:false,processedCount:1,acceptedAt:'2026-09-22T00:00:00Z',sources:[{dataSourceId:'ds_final',status:'SUCCEEDED',partial:false,processedCount:1,retriable:false}]})))
  await waitFor(()=>expect(requests.filter(r=>r.init?.method==='POST')).toHaveLength(2))
  expect(requests.filter(r=>r.init?.method==='POST')[1]?.url).not.toContain('/sync-jobs')
})

describe('OQ-061 in-app alerts at analysis start', () => {
  const prefs = '/api/v1/businesses/biz_1/notification-preferences'
  function analyse(preferences: (init?: RequestInit) => Response) {
    const previous = route
    route = (url, init) =>
      url === prefs
        ? preferences(init)
        : url.endsWith('/twins/build-job')
          ? json(done)
          : init?.method === 'POST'
            ? json(queued)
            : url.endsWith('/jobs/job_1')
              ? json(queued)
              : previous(url, init)
    mount(<TwinAnalysis startFor={{ userId: scope.userId, businessId: scope.businessId }} onDone={vi.fn()} />)
  }
  const twinPost = () => requests.filter((r) => r.init?.method === 'POST' && r.url.endsWith('/twins'))
  it('turns in-app alerts on before the Twin build, keeping the reevaluation choice', async () => {
    analyse((init) =>
      init?.method === 'PUT'
        ? json({ autoReevaluationEnabled: true, inAppAlertEnabled: true, pushEnabled: false })
        : json({ autoReevaluationEnabled: true, inAppAlertEnabled: false, typeSettings: { SALES_DROP: false } }),
    )
    await waitFor(() => expect(twinPost()).toHaveLength(1))
    const put = requests.filter((r) => r.init?.method === 'PUT')
    expect(put.map((r) => r.url)).toEqual([prefs])
    expect(JSON.parse(String(put[0]!.init!.body))).toEqual({
      autoReevaluationEnabled: true,
      inAppAlertEnabled: true,
      pushEnabled: false,
    })
    expect(requests.indexOf(put[0]!)).toBeLessThan(requests.indexOf(twinPost()[0]!))
  })
  it('does not write when in-app alerts are already on', async () => {
    analyse(() => json({ autoReevaluationEnabled: false, inAppAlertEnabled: true }))
    await waitFor(() => expect(twinPost()).toHaveLength(1))
    expect(requests.some((r) => r.url === prefs)).toBe(true)
    expect(requests.some((r) => r.init?.method === 'PUT')).toBe(false)
  })
  it.each([
    ['save', (init?: RequestInit) => init?.method === 'PUT' ? json({ code: 'SERVICE_UNAVAILABLE' }, 503) : json({ autoReevaluationEnabled: false, inAppAlertEnabled: false })],
    ['read', () => json({ code: 'SERVICE_UNAVAILABLE' }, 503)],
  ])('keeps analysing when the preference %s fails', async (_, preferences) => {
    analyse(preferences)
    await waitFor(() => expect(twinPost()).toHaveLength(1))
    expect(await screen.findByRole('heading', { name: '분석 순서를 기다리고 있어요' })).toBeVisible()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
