import { z } from 'zod'
import { apiFetch } from '@/shared/api'
import type { DraftScope } from './scenarioDraftStore'
import type { OperatingPolicy } from './scenarioEditorApi'
const month = z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/)
const source = z.object({
  scenarioVersion: z.number().int().positive(),
  twinVersion: z.number().int().positive(),
  engineVersion: z.string().min(1),
  policyVersion: z.string().min(1),
})
const policy = z.object({
  profileType: z.enum(['KEEP_RESERVE', 'MAX_REVENUE']),
  reserveRatio: z
    .number()
    .nullish()
    .transform((v) => v ?? null),
  basis: z.string(),
  targetMetric: z.string(),
  policyVersion: z.string(),
})
const approval = z.object({
  source,
  operatingPolicy: policy,
  moves: z.array(
    z.object({
      cardId: z.string().min(1),
      scheduleMode: z.enum(['AUTO_PLACED', 'USER_SELECTED']),
      executionMonths: z.array(month).min(1),
      allowedMonths: z.array(month),
      runDurationMonths: z.number().int().min(1).max(12),
    }),
  ),
})
const resultSchema = z.object({
  optimizationId: z.string(),
  scenarioId: z.string(),
  scenarioVersion: z.number().int(),
  twinVersion: z.number().int(),
  resultState: z.enum(['OPTIMAL', 'BEST_IN_REDUCED', 'BEST_SO_FAR', 'INFEASIBLE']),
  feasible: z.boolean(),
  conflicts: z.array(z.object({reason: z.string(), constraints: z.array(z.string())})).optional(),
  plans: z.array(
    z.object({
      planId: z.string(),
      perspective: z.enum(['KEEP_RESERVE', 'MAX_REVENUE']),
      title: z.string().optional(),
      duplicateAcrossProfiles: z.boolean().optional(),
      selectionReason: z.string().nullish(),
      tradeOff: z.string().nullish(),
      actions: z.array(z.string()).optional(),
      approval: approval.nullish().transform((v) => v ?? null),
    }),
  ),
})
export type RecommendationResult = z.infer<typeof resultSchema>
export type RecommendationPlan = RecommendationResult['plans'][number]
export type RecommendationDraft = {
  scenarioId: string
  scenarioVersion: number
  twinVersion: number
}
const root = (s: DraftScope) =>
  `/businesses/${encodeURIComponent(s.businessId)}/stores/${encodeURIComponent(s.storeId)}`
const jobs = (s: DraftScope, id: string) =>
  `/businesses/${encodeURIComponent(s.businessId)}/jobs/${encodeURIComponent(id)}`
const jobSchema = z.object({
  jobId: z.string(),
  type: z.literal('OPTIMIZATION'),
  status: z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']),
  scenarioVersion: z.number().int(),
  twinVersion: z.number().int(),
  scenarioId: z.string().optional(),
  storeId: z.string().optional(),
  businessId: z.string().optional(),
  resultRef: z
    .object({ type: z.enum(['OPTIMIZATION', 'OPTIMIZATION_RUN']), id: z.string() })
    .nullish(),
  error: z.object({ code: z.string(), message: z.string(), retryable: z.boolean() }).nullish(),
  progress: z
    .object({
      processedCount: z.number().int(),
      totalCount: z
        .number()
        .int()
        .nullish()
        .transform((v) => v ?? null),
      unit: z
        .string()
        .nullish()
        .transform((v) => v ?? null),
    })
    .nullish(),
})
export const recommendationApi = {
  start: async (
    s: DraftScope,
    d: RecommendationDraft,
    p: OperatingPolicy,
    key: string,
    signal: AbortSignal,
  ): Promise<{ jobId: string } | { optimizationId: string }> => {
    const raw = await apiFetch<unknown>(
      `${root(s)}/scenarios/${encodeURIComponent(d.scenarioId)}/operating-profile`,
      {
        method: 'POST',
        headers: { 'Idempotency-Key': key },
        body: JSON.stringify({
          operatingPolicy: p,
          autoPlace: true,
          expectedScenarioVersion: d.scenarioVersion,
          expectedTwinVersion: d.twinVersion,
        }),
        signal,
      },
    )
    if (raw && typeof raw === 'object' && 'jobId' in raw) {
      const a = z.object({ jobId: z.string().min(1), type: z.literal('OPTIMIZATION') }).parse(raw)
      return { jobId: a.jobId }
    }
    return z.object({ optimizationId: z.string().min(1) }).parse(raw)
  },
  result: async (s: DraftScope, d: RecommendationDraft, id: string, signal: AbortSignal) => {
    const r = resultSchema.parse(
      await apiFetch<unknown>(`${root(s)}/optimizations/${encodeURIComponent(id)}`, { signal }),
    )
    if (
      r.optimizationId !== id ||
      r.scenarioId !== d.scenarioId ||
      r.scenarioVersion !== d.scenarioVersion ||
      r.twinVersion !== d.twinVersion
    )
      throw Error('추천 기준이 달라졌어요. 초안을 다시 확인해 주세요.')
    for (const p of r.plans)
      if (
        p.approval &&
        (p.approval.source.scenarioVersion !== d.scenarioVersion ||
          p.approval.source.twinVersion !== d.twinVersion ||
          p.approval.operatingPolicy.profileType !== p.perspective)
      )
        throw Error('추천 승인 기준이 일치하지 않아요.')
    return r
  },
  job: async (s: DraftScope, d: RecommendationDraft, id: string, signal: AbortSignal) => {
    const j = jobSchema.parse(await apiFetch<unknown>(jobs(s, id), { signal }))
    if (
      j.jobId !== id ||
      j.scenarioVersion !== d.scenarioVersion ||
      j.twinVersion !== d.twinVersion ||
      (j.scenarioId && j.scenarioId !== d.scenarioId) ||
      (j.storeId && j.storeId !== s.storeId) ||
      (j.businessId && j.businessId !== s.businessId)
    )
      throw Error('추천 계산 기준이 달라요.')
    return j
  },
  cancel: (s: DraftScope, id: string, signal: AbortSignal) =>
    apiFetch<unknown>(`${jobs(s, id)}/cancel`, { method: 'POST', body: '{}', signal }),
}
