import { monthAt } from '../dashboard/model'
import type { ForecastMonth } from '../dashboard/model'
import type { ResultAnalysis } from './analysis'

/** Internal FE view model, NOT the REVIEW SIM-02 DTO. All amounts are engine outputs. */
export interface ResultBasis {
  baseMonth: string
  twinVersion: string
  engineVersion: string
}
export interface ComparisonResult {
  id: string
  label: string
  basis: ResultBasis
  monthly: ForecastMonth[]
  summary: {
    annualNetCashFlow: number
    averageMonthlyNetCashFlow: number
    negativeMonthCount: number
    minimumBalance: number
    minimumBalanceAt: string
    riskResolution: 'DAILY' | 'MONTHLY'
    firstCashGapAt: string | null
    reserveBreachMonthCount: number
  }
}
export interface ComparisonSnapshot {
  businessId: string
  storeId: string
  storeName: string
  asOf: string
  isSample: boolean
  runType: 'FINAL' | 'REEVALUATED'
  scenarioVersion: string
  plan: ComparisonResult
  baseline: ComparisonResult
  historicalMonthly: { month: string; netCashFlow: number | null }[]
  /** Engine-provided plan minus baseline; never inferred from last year's actuals. */
  monthlyDeltas: { month: string; netCashFlow: number }[]
  annualNetCashFlowDelta: number
  limitations: string[]
  analysis?: ResultAnalysis
  /** Optional report projection; never substitute a demo when server evidence is missing. */
  report?: {
    currentBalance: number
    currentBalanceObservedAt?: string
    policyLabel: string
    cardCount: number
    verdict: {
      label: string
      headline: string
      description: string
      tone: 'positive' | 'warning' | 'negative'
    }
    goalChecks: { label: string; passed: boolean }[]
    schedule: { month: string; label: string }[]
    cause: { title: string; description: string; rows: { label: string; amount: number }[] }
    contributions: { name: string; amount: number; note: string }[] | null
    contributionTotal: number | null
  }
}
export interface ComparisonRequest {
  businessId: string
  storeId: string
  resultId: string
  signal: AbortSignal
}
export type ComparisonLoader = (request: ComparisonRequest) => Promise<ComparisonSnapshot | null>

export function validateComparison(data: ComparisonSnapshot, request: ComparisonRequest): void {
  if (
    data.businessId !== request.businessId ||
    data.storeId !== request.storeId ||
    data.plan.id !== request.resultId
  )
    throw new Error('요청한 사업장·결과와 일치하지 않습니다')
  const basis = data.plan.basis
  monthAt(basis.baseMonth, 0)
  if (
    !data.baseline.id ||
    data.baseline.id === data.plan.id ||
    !basis.twinVersion ||
    !basis.engineVersion ||
    (['baseMonth', 'twinVersion', 'engineVersion'] as const).some(
      (key) => basis[key] !== data.baseline.basis[key],
    )
  )
    throw new Error('비교 결과의 기준이 일치하지 않습니다')
  const checkMonths = (rows: { month: string }[], offset = 0) => {
    if (
      rows.length !== 12 ||
      rows.some((row, i) => row.month !== monthAt(basis.baseMonth, i + offset))
    )
      throw new Error('기준월에 맞는 12개월 배열이 필요합니다')
  }
  const amounts = [data.annualNetCashFlowDelta, ...data.monthlyDeltas.map((m) => m.netCashFlow)]
  const report = data.report
  if (report) {
    if (
      !Number.isInteger(report.cardCount) ||
      report.cardCount < 0 ||
      (report.currentBalanceObservedAt !== undefined &&
        !Number.isFinite(Date.parse(report.currentBalanceObservedAt))) ||
      !['positive', 'warning', 'negative'].includes(report.verdict.tone) ||
      report.goalChecks.some((check) => typeof check.passed !== 'boolean') ||
      report.schedule.some((item) => !data.plan.monthly.some((month) => month.month === item.month))
    )
      throw new Error('리포트 표시 정보가 올바르지 않습니다')
    amounts.push(
      report.currentBalance,
      ...report.cause.rows.map((row) => row.amount),
      ...(report.contributions ?? []).map((item) => item.amount),
    )
    if (report.contributionTotal !== null) amounts.push(report.contributionTotal)
  }
  checkMonths(data.historicalMonthly, -12)
  checkMonths(data.monthlyDeltas)
  for (const row of data.historicalMonthly)
    if (row.netCashFlow !== null) amounts.push(row.netCashFlow)
  for (const result of [data.plan, data.baseline]) {
    checkMonths(result.monthly)
    const s = result.summary
    amounts.push(
      s.annualNetCashFlow,
      s.averageMonthlyNetCashFlow,
      s.minimumBalance,
      ...result.monthly.flatMap((m) => [m.inflow, m.outflow, m.netCashFlow, m.endingBalance]),
    )
    if (
      ![s.negativeMonthCount, s.reserveBreachMonthCount].every(
        (n) => Number.isInteger(n) && n >= 0 && n <= 12,
      )
    )
      throw new Error('잘못된 월 수')
    if (!['DAILY', 'MONTHLY'].includes(s.riskResolution)) throw new Error('위험 해상도 필요')
    const inPeriod = (date: string) => {
      const month = date.slice(0, 7)
      const format = s.riskResolution === 'DAILY' ? /^\d{4}-\d{2}-\d{2}$/ : /^\d{4}-\d{2}$/
      return (
        format.test(date) &&
        result.monthly.some((m) => m.month === month) &&
        (s.riskResolution === 'MONTHLY' ||
          (!Number.isNaN(Date.parse(date)) && new Date(date).toISOString().slice(0, 10) === date))
      )
    }
    if (!inPeriod(s.minimumBalanceAt) || (s.firstCashGapAt !== null && !inPeriod(s.firstCashGapAt)))
      throw new Error('위험 시점과 계산 기간·해상도 불일치')
    if (result.monthly.some((m) => m.inflow < 0 || m.outflow < 0))
      throw new Error('유입·유출은 음수가 될 수 없습니다')
  }
  if (amounts.some((value) => !Number.isSafeInteger(value)))
    throw new Error('원 단위 안전 정수 필요')
  if (
    !['FINAL', 'REEVALUATED'].includes(data.runType) ||
    !data.scenarioVersion ||
    !Number.isFinite(Date.parse(data.asOf))
  )
    throw new Error('결과 기준 정보가 필요합니다')
}

/** Only aligns series; no financial calculation or imputation in the browser. */
export function comparisonMonths(data: ComparisonSnapshot) {
  return data.plan.monthly.map((plan, index) => ({
    month: plan.month,
    actualMonth: monthAt(plan.month, -12),
    actual: data.historicalMonthly[index]!.netCashFlow,
    plan,
    baseline: data.baseline.monthly[index]!,
    delta: data.monthlyDeltas[index]!.netCashFlow,
  }))
}
export type ComparisonMonth = ReturnType<typeof comparisonMonths>[number]
