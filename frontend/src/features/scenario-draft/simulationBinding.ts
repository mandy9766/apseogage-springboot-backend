import { z } from 'zod'
import { apiFetch } from '@/shared/api'
import type { DraftScope } from './scenarioDraftStore'
import type { EditorScenario } from './scenarioEditorApi'
import type { SimulationRunBinding } from '@/features/job-status/SimulationExecution'
import type { JobSnapshot, JobScope } from '@/features/job-status/model'
const replySchema = z.object({
  jobId: z.string().min(1),
  type: z.literal('SIMULATION'),
  status: z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']),
  scenarioVersion: z.number().int().positive(),
  twinVersion: z.number().int().positive(),
  scenarioId: z.string().optional(),
  storeId: z.string().optional(),
  businessId: z.string().optional(),
  progress: z
    .object({
      stage: z.string(),
      unit: z
        .string()
        .nullish()
        .transform((value) => value ?? null),
      processedCount: z.number().int().nonnegative(),
      totalCount: z
        .number()
        .int()
        .nonnegative()
        .nullish()
        .transform((value) => value ?? null),
    })
    .nullish(),
  error: z.object({ code: z.string(), message: z.string(), retryable: z.boolean() }).nullish(),
  resultRef: z.object({ type: z.literal('SIMULATION_RESULT'), id: z.string().min(1) }).nullish(),
  retryOfJobId: z.string().nullish(),
})
const stages: Record<string, string> = {
  PREPARING: '계산 자료 준비',
  CALCULATING: '돈 흐름 계산',
  SAVING: '결과 저장',
}
const units: Record<string, string> = {
  PERIOD: '구간',
  CANDIDATE: '후보',
  RESULT: '결과',
  ROUND: '회',
}
export function createSimulationBinding(
  scope: DraftScope,
  draft: EditorScenario,
): SimulationRunBinding {
  const jobScope: JobScope = {
    ...scope,
    kind: 'SIMULATION',
    contextKey: JSON.stringify([draft.scenarioId, draft.scenarioVersion, draft.twinVersion]),
  }
  const parse = (raw: unknown, id?: string) => {
    const job = replySchema.parse(raw)
    if (
      (id && job.jobId !== id) ||
      job.scenarioVersion !== draft.scenarioVersion ||
      job.twinVersion !== draft.twinVersion ||
      (job.scenarioId && job.scenarioId !== draft.scenarioId) ||
      (job.storeId && job.storeId !== scope.storeId) ||
      (job.businessId && job.businessId !== scope.businessId)
    )
      throw Error('계산 기준이 달라요.')
    return job
  }
  const project = (job: z.infer<typeof replySchema>): JobSnapshot => ({
    scope: jobScope,
    jobId: job.jobId,
    status: job.status,
    steps: [],
    currentStepLabel: job.progress ? (stages[job.progress.stage] ?? job.progress.stage) : null,
    count: job.progress?.unit
      ? {
          processed: job.progress.processedCount,
          total: job.progress.totalCount,
          unitLabel: units[job.progress.unit] ?? job.progress.unit,
        }
      : null,
    retryable: job.error?.retryable === true,
    failureReason: job.error
      ? job.error.code.includes('UNAVAILABLE')
        ? 'UNAVAILABLE'
        : job.error.code.includes('VALIDATION') || job.error.code.includes('INPUT')
          ? 'INPUT'
          : 'UNKNOWN'
      : null,
    result: job.resultRef ? { kind: 'SIMULATION_RESULT', id: job.resultRef.id } : null,
    staleInput: false,
  })
  const jobPath = (id: string) =>
    `/businesses/${encodeURIComponent(scope.businessId)}/jobs/${encodeURIComponent(id)}`
  const read = async (id: string, signal: AbortSignal) =>
    parse(await apiFetch<unknown>(jobPath(id), { signal }), id)
  return {
    scope: jobScope,
    scenarioVersion: String(draft.scenarioVersion),
    twinVersion: String(draft.twinVersion),
    loadResult: async () => null,
    adapter: {
      restore: async () => null,
      read: async (_scope, id, signal) => project(await read(id, signal)),
      retry: async (_scope, id, key, signal) => {
        const accepted = parse(
          await apiFetch<unknown>(`${jobPath(id)}/retry`, {
            method: 'POST',
            headers: { 'Idempotency-Key': key },
            body: '{}',
            signal,
          }),
        )
        const detail = await read(accepted.jobId, signal)
        if (detail.retryOfJobId !== id) throw Error('재시도 원본이 달라요.')
        return { job: project(detail), retryOfJobId: id }
      },
    },
    submit: async (key, signal) => {
      const job = parse(
        await apiFetch<unknown>(
          `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/scenarios/${encodeURIComponent(draft.scenarioId)}/simulations`,
          {
            method: 'POST',
            headers: { 'Idempotency-Key': key },
            body: JSON.stringify({
              scenarioVersion: draft.scenarioVersion,
              twinVersion: draft.twinVersion,
              horizonMonths: draft.horizonMonths,
            }),
            signal,
          },
        ),
      )
      return {
        job: project(job),
        scenarioVersion: String(job.scenarioVersion),
        twinVersion: String(job.twinVersion),
      }
    },
  }
}
