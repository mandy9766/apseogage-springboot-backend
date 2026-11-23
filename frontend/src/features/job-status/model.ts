/** FE display projection only. Not a JOB/SYNC wire DTO or readiness approval. */
export type JobStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'
export interface JobScope {
  userId: string
  businessId: string
  storeId: string
  kind: 'INITIAL_SYNC' | 'SIMULATION' | 'OPTIMIZATION' | 'REEVALUATION'
  /** Exact accepted input/version context, not a server operationScope override. */
  contextKey: string
}
export interface JobCount {
  processed: number | null
  total: number | null
  unitLabel: string
}
export interface JobStep {
  id: string
  title: string
  caption: string
  status: JobStatus | null
  count: JobCount | null
}
export interface JobResultRef {
  kind: 'TWIN' | 'SIMULATION_RESULT' | 'OPTIMIZATION'
  id: string
}
export interface JobSnapshot {
  scope: JobScope
  jobId: string
  status: JobStatus
  steps: JobStep[]
  currentStepLabel: string | null
  count: JobCount | null
  retryable: boolean
  failureReason: 'CONNECTION' | 'INPUT' | 'UNAVAILABLE' | 'UNKNOWN' | null
  result: JobResultRef | null
  staleInput: boolean
}
export interface JobAdapter {
  /** Read only; resolve the same context, never create a new job. */
  restore(scope: JobScope, signal: AbortSignal): Promise<JobSnapshot | null>
  read(scope: JobScope, jobId: string, signal: AbortSignal): Promise<JobSnapshot>
  /** Preserve original inputs/versions and map the server retry-parent field here. */
  retry(
    scope: JobScope,
    jobId: string,
    idempotencyKey: string,
    signal: AbortSignal,
  ): Promise<{ job: JobSnapshot; retryOfJobId: string }>
}
export interface JobBinding {
  /** Reconcile a server-owned latest-job cursor on mount before resuming local polling. */
  restoreLatest?: boolean
  scope: JobScope
  adapter: JobAdapter
  jobId?: string
}

export class JobReadError extends Error {
  readonly reason: 'NOT_FOUND' | 'UNAUTHORIZED' | 'INVALID_RESPONSE'
  constructor(reason: 'NOT_FOUND' | 'UNAUTHORIZED' | 'INVALID_RESPONSE') {
    super(reason)
    this.reason = reason
  }
}

export function scopeKey(scope: JobScope): string {
  return JSON.stringify([
    scope.userId,
    scope.businessId,
    scope.storeId,
    scope.kind,
    scope.contextKey,
  ])
}

export function validScope(scope: JobScope): boolean {
  return [scope.userId, scope.businessId, scope.storeId, scope.contextKey].every(
    (value) => typeof value === 'string' && value.trim().length > 0,
  )
}

export function checkedJob(job: JobSnapshot, scope: JobScope, expectedId?: string): JobSnapshot {
  const statuses = ['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']
  const validCount = (count: JobCount | null) =>
    count === null ||
    (!!count &&
      typeof count.unitLabel === 'string' &&
      (count.processed === null || typeof count.processed === 'number') &&
      (count.total === null || typeof count.total === 'number'))
  if (
    !job ||
    !job.scope ||
    !validScope(job.scope) ||
    scopeKey(job.scope) !== scopeKey(scope) ||
    typeof job.jobId !== 'string' ||
    !job.jobId.trim() ||
    (expectedId && job.jobId !== expectedId) ||
    !statuses.includes(job.status) ||
    typeof job.retryable !== 'boolean' ||
    typeof job.staleInput !== 'boolean' ||
    (job.currentStepLabel !== null && typeof job.currentStepLabel !== 'string') ||
    (job.failureReason !== null &&
      !['CONNECTION', 'INPUT', 'UNAVAILABLE', 'UNKNOWN'].includes(job.failureReason)) ||
    !validCount(job.count) ||
    (job.result !== null &&
      (!job.result ||
        !['TWIN', 'SIMULATION_RESULT', 'OPTIMIZATION'].includes(job.result.kind) ||
        typeof job.result.id !== 'string')) ||
    !Array.isArray(job.steps) ||
    !job.steps.every(
      (step) =>
        step &&
        typeof step.id === 'string' &&
        step.id.trim() &&
        typeof step.title === 'string' &&
        typeof step.caption === 'string' &&
        (step.status === null || statuses.includes(step.status)) &&
        validCount(step.count),
    ) ||
    new Set(job.steps.map((step) => step.id)).size !== job.steps.length
  )
    throw new JobReadError('INVALID_RESPONSE')
  return job
}

export function progressPercent(count: JobCount | null): number | null {
  if (
    !count ||
    !Number.isSafeInteger(count.processed) ||
    !Number.isSafeInteger(count.total) ||
    count.processed! < 0 ||
    count.total! <= 0 ||
    count.processed! > count.total! ||
    !count.unitLabel.trim()
  )
    return null
  return Math.floor((count.processed! / count.total!) * 100)
}
