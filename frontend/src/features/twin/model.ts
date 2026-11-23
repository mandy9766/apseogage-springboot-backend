import type { components } from '@/shared/api'
import type { ApprovedAssumptions, EstimatedAssumptions } from './assumptions'
import {
  transactionCategories,
  type TransactionCategory,
} from '@/features/transaction-review/model'

export interface TwinScope {
  userId: string
  businessId: string
  storeId: string
}
export type DiagnosticCategory = {
  category: TransactionCategory
  monthlyAverage: number
  transactionCount: number
}
// Additive 481 response fields; absence remains compatible with older servers/snapshots.
// 생성 타입(schema.d.ts)도 같은 필드를 선택 필드로 선언하므로 Omit 으로 걷어내고
// category 를 TransactionCategory 로 좁힌 프론트 타입으로 덮어쓴다. 교차(&)로 두면
// 요소 필드가 undefined 가능으로 넓어져 typecheck 가 깨진다.
export type TwinDiagnostic = Omit<
  components['schemas']['TwinDiagnostic'],
  'monthlyAverageNetCashFlow' | 'monthlyAverageCashOutByCategory'
> & {
  monthlyAverageNetCashFlow?: number | null
  monthlyAverageCashOutByCategory?: DiagnosticCategory[] | null
}
export type EstimationProvenance = {
  inputVersion: 3
  origin: 'SYSTEM_ESTIMATED'
  scheduleMode?: 'SOURCE_DOCUMENTED' | 'UNKNOWN'
  evidence: {
    itemId: string
    origin: 'SYSTEM_ESTIMATED' | 'SOURCE_DOCUMENTED' | 'USER_CONFIRMED'
    method: string
    sourceRefs: { sourceRef: string; observedAt: string }[]
    limitations: string[]
  }[]
}
type EstimatedFields = {
  estimatedAssumptions?: EstimatedAssumptions | null
  estimationProvenance?: EstimationProvenance | null
}
export type Twin = Omit<
  components['schemas']['TwinViewResponse'],
  'assumptions' | 'diagnostic' | 'estimatedAssumptions' | 'estimationProvenance'
> &
  EstimatedFields & {
    assumptions?: ApprovedAssumptions | null
    diagnostic?: TwinDiagnostic
  }
export type FrozenHeldCardEvidence = {
  evidenceKey: string
  sourceId: string
  kind: 'TRANSACTION' | 'BILL'
  amount: number
  date: string
  status: string
  billed: boolean
  paymentStatus: string
}
export type FrozenDataProvenance = {
  kinds: string[]
  testDataBased: boolean
  datasets: { datasetVersion: string; manifestHash: string }[]
}
export type Baseline = Omit<
  components['schemas']['TwinBaselineResponse'],
  'assumptions' | 'forecastBasis' | 'estimatedAssumptions' | 'estimationProvenance'
> &
  EstimatedFields & {
    assumptions?: ApprovedAssumptions | null
    forecastBasis?:
      | (components['schemas']['ForecastBasis'] & {
          dataProvenance?: FrozenDataProvenance
          heldCardEvidence?: FrozenHeldCardEvidence[]
        })
      | null
  }
export type Calculation = components['schemas']['TwinBaselineCalculation']
export type SavedAssumptions = Omit<
  components['schemas']['TwinAssumptionSaveResponse'],
  'assumptions'
> & { assumptions: ApprovedAssumptions }
export type MonthDetail = components['schemas']['TwinMonthDetailResponse']
export type TwinJob = components['schemas']['TwinJobResponse']
export const twinScopeKey = (scope: TwinScope) =>
  JSON.stringify([scope.userId, scope.businessId, scope.storeId])
export const money = (value: number | null | undefined) =>
  value == null ? '자료 부족' : `${value.toLocaleString('ko-KR')}원`
/** 만원 단위 표기(반올림). 1만원 미만은 원 단위로 그대로 적어 0만원으로 뭉개지 않는다. */
export const manwon = (value: number | null | undefined) => {
  if (value == null) return '자료 부족'
  if (value !== 0 && Math.abs(value) < 10000) return money(value)
  return `${Math.round(value / 10000).toLocaleString('ko-KR')}만원`
}
/** 억·만원 표기(만원 반올림). 239,420,000 → "2억3942만원", 200,000,000 → "2억원". 1만원 미만은 원 단위. */
export const eokManwon = (value: number | null | undefined) => {
  if (value == null) return '자료 부족'
  if (value !== 0 && Math.abs(value) < 10000) return money(value)
  const units = Math.round(Math.abs(value) / 10000)
  const eok = Math.floor(units / 10000)
  const rest = units % 10000
  const sign = value < 0 && units ? '-' : ''
  if (!eok) return `${sign}${rest}만원`
  return `${sign}${eok.toLocaleString('ko-KR')}억${rest ? `${rest}만원` : '원'}`
}
export const monthLabel = (month: string) => `${Number(month.slice(5))}월`
/** 분석 기준 시각을 "9월 26일" 로 적는다 (KST). 읽을 수 없으면 null. */
export function analysisDateLabel(asOf: string | null | undefined) {
  const at = asOf ? new Date(asOf) : undefined
  return at && Number.isFinite(at.getTime())
    ? at.toLocaleDateString('ko-KR', { timeZone: 'Asia/Seoul', month: 'long', day: 'numeric' })
    : null
}
export function validVersion(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
}
export function requireMoney(value: unknown) {
  if (value !== null && (typeof value !== 'number' || !Number.isSafeInteger(value)))
    throw new Error('올바른 금액을 확인할 수 없어요.')
}
function amounts(row: object, keys: string[]) {
  for (const key of keys) requireMoney((row as Record<string, unknown>)[key])
}
function checkedScope(value: Twin | Baseline, scope: TwinScope, version?: number) {
  if (
    !value ||
    value.businessId !== scope.businessId ||
    value.storeId !== scope.storeId ||
    !validVersion(value.twinVersion) ||
    (version !== undefined && value.twinVersion !== version) ||
    typeof value.simulationReady !== 'boolean' ||
    !['INCOMPLETE', 'AVAILABLE', 'COMPLETE'].includes(value.availability ?? '')
  )
    throw new Error('분석 기준을 확인할 수 없어요.')
}
export function checkedTwin(value: Twin, scope: TwinScope, version?: number): Twin {
  checkedScope(value, scope, version)
  amounts(value, ['currentCash'])
  const d = value.diagnostic
  if (!d || !Array.isArray(d.analyzedMonths) || !Array.isArray(d.completedComparisonMonths))
    throw new Error('분석 근거가 없어요.')
  amounts(d, [
    'actualCashIn',
    'actualCashOut',
    'actualNetCashFlow',
    'monthlyAverageCashIn',
    'monthlyAverageCashOut',
    'currentCashBalance',
    'remainingFixedCost',
    'taxReserve',
    'availableCash',
  ])
  for (const row of [...d.analyzedMonths, ...d.completedComparisonMonths])
    amounts(row, ['cashIn', 'cashOut', 'netCashFlow'])
  if (d.monthlyAverageNetCashFlow !== undefined) requireMoney(d.monthlyAverageNetCashFlow)
  if (d.monthlyAverageCashOutByCategory != null) {
    if (!Array.isArray(d.monthlyAverageCashOutByCategory))
      throw new Error('비용 집계를 확인할 수 없어요.')
    const seen = new Set<string>()
    for (const row of d.monthlyAverageCashOutByCategory) {
      if (
        !row ||
        !transactionCategories.includes(row.category) ||
        seen.has(row.category) ||
        !Number.isSafeInteger(row.monthlyAverage) ||
        row.monthlyAverage < 0 ||
        !Number.isSafeInteger(row.transactionCount) ||
        row.transactionCount < 0
      )
        throw new Error('비용 집계를 확인할 수 없어요.')
      seen.add(row.category)
    }
  }
  // 엔진 예정 항목은 표시 전용이다. 없는(이전) 응답은 그대로 통과한다 (S15P21A308-493).
  if (value.upcomingEstimatedCashflows !== undefined) {
    if (!Array.isArray(value.upcomingEstimatedCashflows))
      throw new Error('예정 항목을 확인할 수 없어요.')
    for (const row of value.upcomingEstimatedCashflows)
      if (
        !row ||
        !/^\d{4}-\d{2}-\d{2}$/.test(row.date) ||
        !['IN', 'OUT'].includes(row.direction) ||
        !Number.isSafeInteger(row.amount) ||
        row.amount <= 0 ||
        typeof row.label !== 'string'
      )
        throw new Error('예정 항목을 확인할 수 없어요.')
  }
  return value
}
export function checkedBaseline(value: Baseline, scope: TwinScope, version: number): Baseline {
  checkedScope(value, scope, version)
  if (
    !Array.isArray(value.monthly) ||
    value.monthly.length !== 12 ||
    !/^\d{4}-\d{2}$/.test(value.baseMonth ?? '')
  )
    throw new Error('예상 기간을 확인할 수 없어요.')
  const [year, month] = value.baseMonth!.split('-').map(Number)
  value.monthly.forEach((row, i) => {
    const date = new Date(Date.UTC(year!, month! - 1 + i, 1))
    if (row.month !== date.toISOString().slice(0, 7))
      throw new Error('예상 기간을 확인할 수 없어요.')
    amounts(row, ['revenue', 'cost', 'cashIn', 'cashOut', 'netCashFlow', 'endingBalance'])
  })
  if (!value.summary || !value.currentMonthBasis) throw new Error('예상 근거가 없어요.')
  amounts(value.summary, ['endingBalance'])
  amounts(value, ['minimumReserveAmount'])
  amounts(value.currentMonthBasis, [
    'monthStartBalance',
    'actualCashIn',
    'actualCashOut',
    'expectedCashIn',
    'expectedCashOut',
  ])
  for (const row of value.costComponents ?? []) amounts(row, ['amount'])
  for (const row of value.baselineOperatingExpenseMonthly ?? []) amounts(row, ['amount'])
  if (value.daily != null) {
    if (value.daily.length !== 30) throw new Error('일별 예상 기간을 확인할 수 없어요.')
    value.daily.forEach((row, i) => {
      const date = new Date(`${value.baseDate}T00:00:00Z`)
      date.setUTCDate(date.getUTCDate() + i)
      if (row.date !== date.toISOString().slice(0, 10))
        throw new Error('일별 예상 기간을 확인할 수 없어요.')
      amounts(row, ['startingBalance', 'cashIn', 'cashOut', 'endingBalance'])
    })
  }
  if (value.dailyRisk)
    amounts(value.dailyRisk, [
      'minimumReserveAmount',
      'minimumBalance',
      'maximumShortfall',
      'minimumReserveMargin',
    ])
  if (value.monthlyRisk)
    amounts(value.monthlyRisk, ['minimumMonthEndBalance', 'maximumMonthEndShortfall'])
  return value
}
