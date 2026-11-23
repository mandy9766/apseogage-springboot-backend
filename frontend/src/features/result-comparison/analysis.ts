import { z } from 'zod'
import type { ComparisonSnapshot } from './model'

// Internal read-only projection. SIM-02 remains REVIEW; these are not HTTP DTOs.
const text = z.string().trim().min(1)
const texts = z.array(text)
const money = z.number().refine(Number.isSafeInteger)
const basis = z.object({ baseMonth: text, twinVersion: text, engineVersion: text })
const context = z.object({
  businessId: text,
  storeId: text,
  resultId: text,
  scenarioVersion: text,
  basis,
  asOf: text,
  runType: z.enum(['FINAL', 'REEVALUATED']),
})
const cause = z.object({
  title: text,
  description: text,
  rows: z.array(z.object({ label: text, amount: money })),
  evidence: texts,
})
const candidate = z.object({
  suggestionId: text,
  candidateResultId: text,
  basis,
  riskResolution: z.enum(['DAILY', 'MONTHLY']),
  change: text,
  minimumBalance: money,
  minimumBalanceDelta: money,
  tradeoffs: texts.nullable(),
  evidence: texts,
  limitations: texts,
})
const evidence = z.object({
  sources: z.array(
    z.object({
      label: text,
      period: text.nullable(),
      asOf: text.refine((v) => Number.isFinite(Date.parse(v))).nullable(),
      quality: text.nullable(),
    }),
  ),
  assumptions: texts,
  limitations: texts,
  forecastModelVersion: text.nullable(),
})
export type AnalysisSection<T> =
  { status: 'ready'; data: T } | { status: 'unavailable' | 'loading' | 'error' }
type DisplaySection<T> = AnalysisSection<T> | { status: 'invalid' | 'mismatch' }
export type CauseAnalysis = z.infer<typeof cause> & { explanation?: AnalysisSection<string> }
export type ImprovementCandidate = z.infer<typeof candidate>
export type ResultEvidence = z.infer<typeof evidence>
export interface ResultAnalysis {
  context: z.infer<typeof context>
  cause: AnalysisSection<CauseAnalysis>
  improvements: AnalysisSection<ImprovementCandidate[]>
  evidence: AnalysisSection<ResultEvidence>
}

function record(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object'
}
function readSection<T>(input: unknown, schema: z.ZodType<T>): DisplaySection<T> {
  if (input === undefined) return { status: 'unavailable' }
  if (!record(input)) return { status: 'invalid' }
  if (input.status === 'unavailable' || input.status === 'loading' || input.status === 'error')
    return { status: input.status }
  if (input.status !== 'ready') return { status: 'invalid' }
  const parsed = schema.safeParse(input.data)
  return parsed.success ? { status: 'ready', data: parsed.data } : { status: 'invalid' }
}
const sameBasis = (a: z.infer<typeof basis>, b: z.infer<typeof basis>) =>
  a.baseMonth === b.baseMonth &&
  a.twinVersion === b.twinVersion &&
  a.engineVersion === b.engineVersion

/** Reject only stale/malformed analysis, never hide a valid original Engine result for AI failure. */
export function readAnalysis(data: ComparisonSnapshot) {
  const raw: unknown = data.analysis
  const parsed = record(raw) ? context.safeParse(raw.context) : null
  const c = parsed?.success ? parsed.data : null
  const matches =
    c &&
    c.businessId === data.businessId &&
    c.storeId === data.storeId &&
    c.resultId === data.plan.id &&
    c.scenarioVersion === data.scenarioVersion &&
    c.asOf === data.asOf &&
    c.runType === data.runType &&
    sameBasis(c.basis, data.plan.basis)
  if (!matches) {
    const status = raw === undefined ? ('unavailable' as const) : ('mismatch' as const)
    return {
      cause: { status },
      explanation: { status },
      improvements: { status },
      evidence: { status },
    }
  }
  const validRaw = raw as unknown as ResultAnalysis
  const improvements = readSection(validRaw.improvements, z.array(candidate))
  if (improvements.status === 'ready') {
    const items = improvements.data
    if (
      new Set(items.map((v) => v.suggestionId)).size !== items.length ||
      new Set(items.map((v) => v.candidateResultId)).size !== items.length ||
      items.some(
        (v) =>
          v.candidateResultId === data.plan.id ||
          v.candidateResultId === data.baseline.id ||
          !sameBasis(v.basis, data.plan.basis) ||
          v.riskResolution !== data.plan.summary.riskResolution,
      )
    ) {
      return {
        cause: readSection(validRaw.cause, cause),
        explanation: readExplanation(validRaw),
        improvements: { status: 'invalid' as const },
        evidence: readSection(validRaw.evidence, evidence),
      }
    }
  }
  return {
    cause: readSection(validRaw.cause, cause),
    explanation: readExplanation(validRaw),
    improvements,
    evidence: readSection(validRaw.evidence, evidence),
  }
}

function readExplanation(raw: ResultAnalysis) {
  // AI text is optional and independently validated; malformed text must not discard Engine facts.
  const part: unknown = raw.cause
  return readSection(record(part) && record(part.data) ? part.data.explanation : undefined, text)
}
