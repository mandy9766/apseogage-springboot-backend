import { z } from 'zod'
import { apiFetch } from '@/shared/api'
import type { ReadScope } from '@/features/diagnostic-summary/api'
import { monthAt } from '@/features/dashboard/model'
import { isPublicResultId } from './explanation-api'

const money = z.number().int().refine(Number.isSafeInteger)
const month = z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/)
const date = z.iso.date()
const optionalMoney = money.nullish()
const basis = z.object({
  baseDate: date,
  baseMonth: month,
  twinVersion: money.positive(),
  scenarioVersion: money.positive(),
  engineVersion: z.string().min(1),
})
const riskBasis = z.object({
  from: z.string(),
  to: z.string(),
  resolution: z.enum(['DAILY', 'MONTHLY']),
  limitations: z.array(z.string()),
})
const dailyRisk = z.object({
  riskBasis,
  minimumReserveAmount: money,
  minimumBalance: money,
  minimumBalanceAt: date,
  maximumShortfall: money,
  minimumReserveMargin: money,
  firstCashGapAt: date.nullish(),
  firstReserveBreachAt: date.nullish(),
  cashGapRecoveryAt: date.nullish(),
  reserveRecoveryAt: date.nullish(),
})
const monthly = z.object({
  month,
  cashIn: money,
  cashOut: money,
  netCashFlow: money,
  endingBalance: money,
  revenue: optionalMoney,
  operatingExpense: optionalMoney,
})
const reportSchema = z.object({
  resultId: z.string(),
  scenarioId: z
    .string()
    .regex(/^scn_[0-9A-HJKMNP-TV-Z]{26}$/)
    .nullish(),
  resultKind: z.enum(['FINAL', 'REEVALUATED']),
  basis,
  verdict: z.object({ level: z.enum(['SAFE', 'WARNING', 'CRITICAL']), reason: z.string() }),
  summary: z.object({
    annualNetCashFlow: money,
    averageMonthlyNetCashFlow: money,
    negativeNetCashFlowMonthCount: money.min(0).max(12),
    endingBalance: money,
  }),
  dailyRisk,
  monthlyRisk: z.object({
    riskBasis,
    minimumMonthEndBalance: money,
    minimumMonthEndBalanceMonth: month,
    firstCashGapMonth: month.nullish(),
    firstReserveBreachMonth: month.nullish(),
    reserveBreachMonthCount: money.min(0).max(12),
    maximumMonthEndShortfall: money,
    minimumGoalMargin: optionalMoney,
    cashGapRecoveryMonth: month.nullish(),
    reserveRecoveryMonth: month.nullish(),
  }),
  currentMonthBasis: z.object({
    month: month.optional(),
    monthStartBalance: optionalMoney,
    actualThrough: z.string().optional(),
    actualCashIn: optionalMoney,
    actualCashOut: optionalMoney,
    expectedCashIn: optionalMoney,
    expectedCashOut: optionalMoney,
  }),
  historicalActualMonthly: z.array(z.object({ month, netCashFlow: money.nullable() })),
  scenarioMonthly: z.array(monthly),
  baselineMonthly: z.array(monthly),
  operatingPolicy: z
    .object({
      profileType: z.enum(['KEEP_RESERVE', 'MAX_REVENUE']),
      reserveRatio: z.number().min(0).max(1).nullish(),
      // 목표 문구를 정책 버전에 맞춘다 — V7·V8 은 그 달 순현금흐름, V6 은 월말 잔액 (BR-046)
      targetMetric: z.string().nullish(),
    })
    .nullish(),
  goalEvaluation: z
    .object({
      status: z.enum(['MET', 'TARGET_SHORTFALL', 'INFEASIBLE', 'NOT_EVALUABLE']),
      riskResolution: z.enum(['DAILY', 'MONTHLY', 'MIXED']),
      shortfallMonthCount: money.min(0).max(12),
      limitations: z.array(z.string()),
    })
    .nullish(),
  causeContributions: z.array(
    z.object({
      cardId: z.string().nullish(),
      label: z.string(),
      impactAmount: money,
      share: z.number().min(0).max(1),
    }),
  ),
  improvementSuggestions: z
    .array(
      z.object({
        suggestionId: z.string(),
        candidateResultId: z.string().refine(isPublicResultId),
        change: z.string(),
        minimumBalance: money,
        minimumBalanceDelta: money,
        tradeoffs: z.array(z.string()).nullish(),
        evidence: z.array(z.string()),
        limitations: z.array(z.string()),
        rank: money.positive(),
        // 후보 결과에 저장된 월말 잔액 (2026-09-28). 없으면 그래프를 그리지 않는다.
        monthlyEndingBalances: z.array(z.object({ month, endingBalance: money })).nullish(),
      }),
    )
    .max(10),
  dataBasis: z.object({
    actualRange: z.object({ from: date, to: date }).nullish(),
    confidence: z.string().nullish(),
    limitations: z.array(z.string()),
  }),
})
export type SimulationReport = z.infer<typeof reportSchema>
const dailySchema = z.object({
  resultId: z.string(),
  scenarioId: z
    .string()
    .regex(/^scn_[0-9A-HJKMNP-TV-Z]{26}$/)
    .nullish(),
  basis,
  granularity: z.literal('DAILY'),
  dailyRisk,
  days: z.array(
    z.object({
      date,
      startingBalance: money,
      cashIn: money,
      cashOut: money,
      endingBalance: money,
      confidence: z.enum(['HIGH', 'MEDIUM', 'LOW']).nullish(),
      events: z.array(
        z.object({
          eventId: z.string(),
          label: z.string().nullish(),
          direction: z.enum(['IN', 'OUT']),
          amount: money,
          status: z.enum(['OBSERVED', 'EXPECTED', 'PLANNED', 'SCENARIO']),
          sourceType: z.string(),
        }),
      ),
    }),
  ),
})
export type SimulationDaily = z.infer<typeof dailySchema>
function path(scope: ReadScope, resultId: string) {
  if (!isPublicResultId(resultId)) throw new Error('Invalid result ID')
  return `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/simulation-results/${resultId}`
}
export async function loadSimulationReport(
  scope: ReadScope,
  resultId: string,
  signal: AbortSignal,
) {
  const result = reportSchema.parse(await apiFetch(path(scope, resultId), { signal }))
  if (
    result.resultId !== resultId ||
    result.dailyRisk.riskBasis.resolution !== 'DAILY' ||
    result.monthlyRisk.riskBasis.resolution !== 'MONTHLY'
  )
    throw new Error('Result basis mismatch')
  for (const [rows, offset, required] of [
    [result.scenarioMonthly, 0, true],
    [result.baselineMonthly, 0, false],
    [result.historicalActualMonthly, -12, false],
  ] as const) {
    if (!required && rows.length === 0) continue
    if (
      rows.length !== 12 ||
      rows.some((row, i) => row.month !== monthAt(result.basis.baseMonth, i + offset))
    )
      throw new Error('Result month axis mismatch')
  }
  return result
}
export async function loadSimulationDaily(
  scope: ReadScope,
  resultId: string,
  expected: SimulationReport['basis'],
  signal: AbortSignal,
) {
  const result = dailySchema.parse(await apiFetch(`${path(scope, resultId)}/daily`, { signal }))
  if (
    result.resultId !== resultId ||
    (Object.keys(expected) as (keyof typeof expected)[]).some(
      (k) => result.basis[k] !== expected[k],
    )
  )
    throw new Error('Daily result basis mismatch')
  const range = result.dailyRisk.riskBasis
  if (
    range.resolution !== 'DAILY' ||
    result.days.some(
      (d, i) =>
        d.date < range.from || d.date > range.to || (i > 0 && d.date <= result.days[i - 1]!.date),
    )
  )
    throw new Error('Daily result range mismatch')
  return result
}
