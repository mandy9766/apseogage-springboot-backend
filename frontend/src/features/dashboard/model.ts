/** FE display model, not an API DTO. Financial values come from one result snapshot. */
export interface ForecastMonth {
  month: string
  inflow: number
  outflow: number
  netCashFlow: number
  endingBalance: number
}

export interface DashboardSnapshot {
  businessId: string
  storeId: string
  storeName: string
  baseMonth: string
  asOf: string
  isSample: boolean
  result: { id: string; version: string; type: 'BASELINE' | 'ACTIVE_PLAN'; label: string }
  currentCashBalance: number
  historicalMonthly: { month: string; netCashFlow: number }[]
  forecastMonthly: ForecastMonth[]
  /** Read-only schedule from the same result; null/absent means not loaded, [] means empty. */
  planSchedule?:
    { id: string; resultId: string; month: string; title: string; cashDelta: number }[] | null
  summary: {
    thisMonthNetCashFlow: number
    nextThreeMonthsNetCashFlow: number
    minimumBalance: number
    minimumBalanceAt: string
    lowestNetCashFlowMonth: string
    riskResolution: 'DAILY' | 'MONTHLY'
    firstCashGapAt: string | null
    limitations: string[]
  }
}

export interface DashboardRequest {
  businessId: string
  storeId: string
  signal: AbortSignal
}
export type DashboardLoader = (request: DashboardRequest) => Promise<DashboardSnapshot | null>

export function monthAt(baseMonth: string, offset: number): string {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(baseMonth)) throw new Error('잘못된 기준월')
  const [year = 0, month = 0] = baseMonth.split('-').map(Number)
  const index = year * 12 + month - 1 + offset
  return `${Math.floor(index / 12)}-${String((index % 12) + 1).padStart(2, '0')}`
}

export function monthLabel(month: string): string {
  return `${month.slice(0, 4)}년 ${Number(month.slice(5))}월`
}

export function validateDashboard(
  data: DashboardSnapshot,
  businessId: string,
  storeId: string,
): void {
  if (data.businessId !== businessId || data.storeId !== storeId) throw new Error('사업장 불일치')
  monthAt(data.baseMonth, 0)
  if (
    data.forecastMonthly.length !== 12 ||
    data.forecastMonthly.some((m, i) => m.month !== monthAt(data.baseMonth, i))
  ) {
    throw new Error('기준월 포함 12개월 결과가 필요합니다')
  }
  const amounts = [
    data.currentCashBalance,
    data.summary.thisMonthNetCashFlow,
    data.summary.nextThreeMonthsNetCashFlow,
    data.summary.minimumBalance,
    ...data.historicalMonthly.map((m) => m.netCashFlow),
    ...data.forecastMonthly.flatMap((m) => [m.inflow, m.outflow, m.netCashFlow, m.endingBalance]),
  ]
  if (amounts.some((v) => !Number.isSafeInteger(v)))
    throw new Error('원 단위 안전 정수 금액이 필요합니다')
  const historyMonths = new Set(data.historicalMonthly.map((m) => m.month))
  if (
    historyMonths.size !== data.historicalMonthly.length ||
    data.historicalMonthly.some(
      (m) =>
        !Array.from({ length: 12 }, (_, i) => monthAt(data.baseMonth, i - 12)).includes(m.month),
    )
  ) {
    throw new Error('실적 기간 불일치')
  }
  if (!data.forecastMonthly.some((m) => m.month === data.summary.lowestNetCashFlowMonth))
    throw new Error('최저 월 불일치')
  const schedule = data.planSchedule ?? []
  if (
    new Set(schedule.map((item) => item.id)).size !== schedule.length ||
    schedule.some(
      (item) =>
        item.resultId !== data.result.id ||
        !data.forecastMonthly.some((month) => month.month === item.month) ||
        !Number.isSafeInteger(item.cashDelta),
    )
  )
    throw new Error('계획 일정의 결과·기간·금액 불일치')
}

export type CashFlowChartData = Pick<DashboardSnapshot, 'result' | 'historicalMonthly' | 'forecastMonthly'> & {
  summary: Pick<DashboardSnapshot['summary'], 'lowestNetCashFlowMonth'>
}

export function createChartMonths(data: Pick<DashboardSnapshot, 'historicalMonthly' | 'forecastMonthly'>) {
  const actual = new Map(data.historicalMonthly.map((m) => [m.month, m.netCashFlow]))
  return data.forecastMonthly.map((m) => {
    const actualMonth = monthAt(m.month, -12)
    return { ...m, actualMonth, actual: actual.get(actualMonth) ?? null }
  })
}
