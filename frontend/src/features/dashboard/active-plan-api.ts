import { z } from 'zod'
import { apiFetch } from '@/shared/api'
import type { ReadScope } from '@/features/diagnostic-summary/api'
import { loadSimulationReport } from '@/features/result-comparison/result-api'

const id = (prefix: string) =>
  z.string().regex(new RegExp(`^${prefix}_[0-7][0-9A-HJKMNP-TV-Z]{25}$`))
const integer = z.number().int().refine(Number.isSafeInteger)
const month = z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/)
const evaluation = z.object({
  resultId: id('res'),
  twinVersion: integer.positive(),
  minimumMonthEndBalance: integer,
  firstCashGapMonth: month.nullable(),
})
const plan = z.object({
  scenarioId: id('scn'),
  name: z.string().min(1),
  status: z.literal('ACTIVE'),
  scenarioVersion: integer.positive(),
  savedEvaluation: evaluation.nullable(),
  latestReevaluation: evaluation.nullable(),
  stale: z.boolean(),
  lastReevaluatedAt: z.string().datetime({ offset: true }).nullable(),
  cardTimeline: z.array(
    z.object({
      cardId: z.string().min(1),
      title: z.string().min(1),
      executionMonths: z.array(month),
      completed: z.boolean().nullable(),
    }),
  ),
})
const pageSchema = z.object({
  content: z.array(plan).max(1),
  page: z.object({
    number: z.literal(0),
    size: z.literal(20),
    totalElements: integer.min(0).max(1),
    totalPages: integer.min(0).max(1),
  }),
})

/** SCN-01 ACTIVE and SIM-02 must describe one immutable scenario/result basis. */
export async function loadActivePlan(scope: ReadScope, signal: AbortSignal) {
  const base = `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}`
  const page = pageSchema.parse(
    await apiFetch(
      `${base}/scenarios?status=ACTIVE&page=0&size=20&includeEvaluationSummary=true&includeCardTimeline=true`,
      { signal },
    ),
  )
  if (
    page.content.length !== page.page.totalElements ||
    page.page.totalPages !== (page.content.length ? 1 : 0)
  )
    throw new Error('Active plan page mismatch')
  const selected = page.content[0]
  if (!selected) return null
  const basis = selected.latestReevaluation ?? selected.savedEvaluation
  if (!basis) throw new Error('Active plan has no stored result')
  const report = await loadSimulationReport(scope, basis.resultId, signal)
  if (
    report.scenarioId !== selected.scenarioId ||
    report.basis.scenarioVersion !== selected.scenarioVersion ||
    report.basis.twinVersion !== basis.twinVersion ||
    report.monthlyRisk.minimumMonthEndBalance !== basis.minimumMonthEndBalance ||
    (report.monthlyRisk.firstCashGapMonth ?? null) !== basis.firstCashGapMonth
  )
    throw new Error('Active plan result basis mismatch')
  if (
    new Set(selected.cardTimeline.map((card) => card.cardId)).size !==
      selected.cardTimeline.length ||
    selected.cardTimeline.some(
      (card) => new Set(card.executionMonths).size !== card.executionMonths.length,
    )
  )
    throw new Error('Duplicate active plan schedule')
  return { plan: selected, report }
}
export type ActivePlanData = NonNullable<Awaited<ReturnType<typeof loadActivePlan>>>
