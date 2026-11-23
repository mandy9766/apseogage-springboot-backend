import { z } from 'zod'
import { apiFetch, ApiError } from '@/shared/api'
import {
  JobReadError,
  type JobAdapter,
  type JobScope,
  type JobSnapshot,
} from '@/features/job-status/model'
import type { ReadScope } from '@/features/diagnostic-summary/api'
const integer = z.number().int().refine(Number.isSafeInteger)
const id = (prefix: string) =>
  z.string().regex(new RegExp(`^${prefix}_[0-7][0-9A-HJKMNP-TV-Z]{25}$`))
const statuses = z.enum(['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED'])
const reference = z
  .object({ type: z.literal('SIMULATION_RESULT'), id: id('res') })
  .nullable()
  .default(null)
const receipt = z.object({
  jobId: id('job'),
  status: statuses,
  scenarioId: id('scn'),
  scenarioVersion: integer.positive(),
  sourceResultId: id('res'),
  targetTwinVersion: integer.positive(),
  reused: z.boolean(),
  resultRef: reference,
})
export interface ReevaluationSource {
  scenarioId: string
  scenarioVersion: number
  sourceResultId: string
  twinVersion: number
}
const base = (scope: ReadScope) =>
  `/businesses/${encodeURIComponent(scope.businessId)}/stores/${encodeURIComponent(scope.storeId)}/scenarios`
export async function submitPublicReevaluation(
  scope: ReadScope,
  source: ReevaluationSource,
  key: string,
  signal: AbortSignal,
) {
  const data = receipt.parse(
    await apiFetch(`${base(scope)}/${source.scenarioId}/reevaluate`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: JSON.stringify({
        trigger: 'USER_REQUESTED',
        expectedScenarioVersion: source.scenarioVersion,
        expectedTwinVersion: source.twinVersion,
        compareWithSaved: true,
      }),
      signal,
    }),
  )
  if (
    data.scenarioId !== source.scenarioId ||
    data.scenarioVersion !== source.scenarioVersion ||
    data.sourceResultId !== source.sourceResultId ||
    data.targetTwinVersion !== source.twinVersion
  )
    throw new Error('Reevaluation receipt mismatch')
  return data
}
export async function activatePublicPlan(
  scope: ReadScope,
  scenarioId: string,
  signal?: AbortSignal,
) {
  const data = z
    .object({
      scenarioId: id('scn'),
      status: z.literal('ACTIVE'),
      autoReevaluationEnabled: z.boolean(),
    })
    .parse(await apiFetch(`${base(scope)}/${scenarioId}/activate`, { method: 'POST', signal }))
  if (data.scenarioId !== scenarioId) throw new Error('Activation scope mismatch')
  return data
}
export function reevaluationJobAdapter(source: ReevaluationSource): JobAdapter {
  const read = async (
    scope: JobScope,
    jobId: string,
    signal: AbortSignal,
    expectedParent?: string,
  ): Promise<JobSnapshot> => {
    try {
      const job = z
        .object({
          jobId: id('job'),
          type: z.literal('REEVALUATION'),
          businessId: z.string(),
          storeId: z.string(),
          scenarioId: id('scn'),
          scenarioVersion: integer,
          twinVersion: integer,
          status: statuses,
          resultRef: reference,
          error: z.object({ retryable: z.boolean() }).nullable().default(null),
          progress: z
            .object({
              stage: z.string(),
              unit: z.string().nullable().default(null),
              processedCount: integer.nullable().default(null),
              totalCount: integer.nullable().default(null),
            })
            .nullable()
            .default(null),
          retryOfJobId: z.string().nullable().default(null),
        })
        .parse(
          await apiFetch(`/businesses/${encodeURIComponent(scope.businessId)}/jobs/${jobId}`, {
            signal,
          }),
        )
      if (
        (expectedParent !== undefined && job.retryOfJobId !== expectedParent) ||
        job.jobId !== jobId ||
        job.businessId !== scope.businessId ||
        job.storeId !== scope.storeId ||
        job.scenarioId !== source.scenarioId ||
        job.scenarioVersion !== source.scenarioVersion ||
        job.twinVersion !== source.twinVersion ||
        (job.status === 'SUCCEEDED' && !job.resultRef)
      )
        throw new JobReadError('INVALID_RESPONSE')
      return {
        scope,
        jobId,
        status: job.status,
        currentStepLabel: job.progress?.stage ?? null,
        count: job.progress?.unit
          ? {
              processed: job.progress.processedCount,
              total: job.progress.totalCount,
              unitLabel: job.progress.unit,
            }
          : null,
        steps: [],
        retryable: job.error?.retryable ?? false,
        failureReason: job.status === 'FAILED' ? 'UNAVAILABLE' : null,
        result: job.resultRef ? { kind: 'SIMULATION_RESULT', id: job.resultRef.id } : null,
        staleInput: false,
      }
    } catch (error) {
      if (
        error instanceof ApiError &&
        (error.status === 401 || error.status === 403 || error.status === 404)
      )
        throw new JobReadError(error.status === 404 ? 'NOT_FOUND' : 'UNAUTHORIZED')
      throw error
    }
  }
  return {
    restore: async () => null,
    read,
    retry: async (scope, jobId, key, signal) => {
      const accepted = z
        .object({ jobId: id('job') })
        .parse(
          await apiFetch(
            `/businesses/${encodeURIComponent(scope.businessId)}/jobs/${jobId}/retry`,
            { method: 'POST', headers: { 'Idempotency-Key': key }, signal },
          ),
        )
      return { job: await read(scope, accepted.jobId, signal, jobId), retryOfJobId: jobId }
    },
  }
}
