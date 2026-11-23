import { z } from 'zod'
import { apiFetch, type components } from '@/shared/api'

export type DiagnosticSummaryResponse = components['schemas']['AiDiagnosticsSummaryResponse']
export type ReadScope = { businessId: string; storeId: string }
const timestamp = z.string().refine((value) => Number.isFinite(Date.parse(value)))
const count = z.number().int().nonnegative().refine(Number.isSafeInteger)
export const summarySchema = z.object({
  month: z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/),
  summaryStatus: z.enum(['VERIFIED', 'DISCARDED', 'UNAVAILABLE']),
  // Financial uses NON_NULL serialization. Omitted nullable fields remain unavailable.
  headline: z.string().nullable().default(null),
  body: z.array(z.string()).nullable().default(null),
  metrics: z.array(
    z.object({
      code: z.string(),
      label: z.string(),
      value: z.number().finite(),
      unit: z.enum(['KRW', 'PERCENT', 'COUNT', 'DAYS']),
      period: z.object({ from: z.string(), to: z.string() }),
    }),
  ),
  basis: z.object({
    twinVersion: count,
    asOf: timestamp,
    sourceSyncedAt: timestamp,
    stale: z.boolean(),
  }),
  coverage: z.object({ unclassifiedTransactionCount: count, unmatchedSettlementCount: count }),
  limitations: z.array(z.string()),
  notice: z.string().nullable().default(null),
  verification: z.object({ checkedFigures: count, mismatchCount: count }),
})

/** AI-15 `period`. YEAR 는 요약 리포트의 최근 1년 요약이고 month 를 쓰지 않는다 (OQ-065). */
export type SummaryPeriod = 'MONTH' | 'YEAR'

export async function loadDiagnosticSummary(
  scope: ReadScope,
  signal: AbortSignal,
  month?: string,
  period?: SummaryPeriod,
): Promise<DiagnosticSummaryResponse> {
  const path = `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/diagnostics/summary`
  const query = [
    month ? `month=${encodeURIComponent(month)}` : '',
    period ? `period=${period}` : '',
  ].filter(Boolean)
  const suffix = query.length ? `?${query.join('&')}` : ''
  const summary = summarySchema.parse(
    await apiFetch<DiagnosticSummaryResponse>(path + suffix, { signal }),
  )
  if (month && summary.month !== month) throw new Error('요청한 월과 진단 기준이 달라요.')
  return summary
}

export function metricValue(metric: DiagnosticSummaryResponse['metrics'][number]) {
  const suffix = { KRW: '원', PERCENT: '%', COUNT: '건', DAYS: '일' }[metric.unit]
  return `${metric.value.toLocaleString('ko-KR')}${suffix}`
}
export function displayTime(value: string) {
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(value))
}
