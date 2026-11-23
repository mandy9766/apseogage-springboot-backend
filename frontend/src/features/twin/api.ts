import { apiFetch, ApiError, type components } from '@/shared/api'
import { decodeTwinResponse } from './decimal'
import {
  checkedBaseline,
  checkedTwin,
  validVersion,
  type Baseline,
  type Twin,
  type TwinJob,
  type TwinScope,
  type SavedAssumptions,
  type Calculation,
  type MonthDetail,
  requireMoney,
} from './model'
import {
  JobReadError,
  type JobAdapter,
  type JobScope,
  type JobSnapshot,
} from '@/features/job-status/model'

const storePath = (s: TwinScope) =>
  `/businesses/${encodeURIComponent(s.businessId)}/stores/${encodeURIComponent(s.storeId)}`
const jobPath = (s: TwinScope, id: string) =>
  `/businesses/${encodeURIComponent(s.businessId)}/jobs/${encodeURIComponent(id)}`
export const twinApi = {
  current: async (s: TwinScope, signal?: AbortSignal) =>
    checkedTwin(
      await apiFetch<Twin>(`${storePath(s)}/twins/current`, {
        signal,
        cache: 'no-store',
        decodeSuccess: decodeTwinResponse,
      }),
      s,
    ),
  version: async (s: TwinScope, v: number, signal?: AbortSignal) =>
    checkedTwin(
      await apiFetch<Twin>(`${storePath(s)}/twins/${v}`, {
        signal,
        cache: 'no-store',
        decodeSuccess: decodeTwinResponse,
      }),
      s,
      v,
    ),
  baseline: async (s: TwinScope, v: number, signal?: AbortSignal) =>
    checkedBaseline(
      await apiFetch<Baseline>(`${storePath(s)}/baseline?twinVersion=${v}&include=monthly,daily`, {
        signal,
        cache: 'no-store',
        decodeSuccess: decodeTwinResponse,
      }),
      s,
      v,
    ),
  saveAssumptions: async (
    s: TwinScope,
    version: number,
    key: string,
    body: string,
    signal?: AbortSignal,
  ) => {
    const saved = await apiFetch<SavedAssumptions>(`${storePath(s)}/twins/current/assumptions`, {
      method: 'PUT',
      headers: { 'If-Match': String(version), 'Idempotency-Key': key },
      body,
      signal,
      decodeSuccess: decodeTwinResponse,
    })
    if (
      !validVersion(saved.twinVersion) ||
      !saved.assumptions ||
      !saved.calculation ||
      !saved.readiness ||
      saved.rerunRequired !== true
    )
      throw new Error('저장 결과를 확인할 수 없어요. 같은 입력으로 다시 시도해 주세요.')
    return saved
  },
  retryBaseline: (s: TwinScope, version: number, signal?: AbortSignal) =>
    apiFetch<Calculation>(`${storePath(s)}/baseline/retry`, {
      method: 'POST',
      body: JSON.stringify({ twinVersion: version }),
      signal,
      cache: 'no-store',
    }),
  month: async (
    s: TwinScope,
    v: number,
    month: string,
    direction: 'ALL' | 'IN' | 'OUT',
    page: number,
    signal?: AbortSignal,
    size = 8,
  ) => {
    const data = await apiFetch<MonthDetail>(
      `${storePath(s)}/twins/${v}/months/${month}?direction=${direction}&page=${page}&size=${size}`,
      { signal, cache: 'no-store' },
    )
    if (
      data.twinVersion !== v ||
      data.month !== month ||
      data.page !== page ||
      data.size !== size ||
      !data.summary ||
      !Array.isArray(data.items)
    )
      throw new Error('선택한 월의 근거를 확인할 수 없어요.')
    for (const amount of Object.values(data.summary)) requireMoney(amount)
    for (const row of data.items) requireMoney(row.amount)
    return data
  },
  latestJob: async (s: TwinScope, signal?: AbortSignal) => {
    try {
      return await apiFetch<TwinJob>(`${storePath(s)}/twins/build-job`, { signal })
    } catch (e) {
      if (e instanceof ApiError && e.status === 404 && e.body.code === 'JOB_NOT_FOUND') return null
      throw e
    }
  },
  job: (s: TwinScope, id: string, signal?: AbortSignal) =>
    apiFetch<TwinJob>(jobPath(s, id), { signal }),
  create: (
    s: TwinScope,
    key: string,
    signal?: AbortSignal,
    reason: 'INITIAL' | 'USER_CONFIRMATION' = 'INITIAL',
  ) =>
    apiFetch<components['schemas']['TwinAcceptanceResponse']>(`${storePath(s)}/twins`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: JSON.stringify({ reason }),
      signal,
    }),
  retry: (s: TwinScope, id: string, key: string, signal?: AbortSignal) =>
    apiFetch<components['schemas']['TwinAcceptanceResponse']>(`${jobPath(s, id)}/retry`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      signal,
    }),
}
export const buildScope = (s: TwinScope): JobScope => ({
  ...s,
  kind: 'INITIAL_SYNC',
  contextKey: 'manual-twin-build',
})
export function projectJob(job: TwinJob, scope: JobScope): JobSnapshot {
  if (
    !job ||
    job.type !== 'TWIN_BUILD' ||
    !job.jobId ||
    !['QUEUED', 'RUNNING', 'FAILED', 'SUCCEEDED'].includes(job.status ?? '') ||
    typeof job.retryable !== 'boolean' ||
    (job.status === 'SUCCEEDED' &&
      (job.resultRef?.type !== 'TWIN' || !validVersion(job.resultRef.twinVersion)))
  )
    throw new JobReadError('INVALID_RESPONSE')
  return {
    scope,
    jobId: job.jobId,
    status: job.status as JobSnapshot['status'],
    retryable: job.retryable,
    // 단계 이름이 없다(TWIN_BUILD 는 stage 만 준다). 지어낸 이름을 보이지 않는다.
    currentStepLabel: '',
    count: null,
    staleInput: job.staleTwin === true,
    failureReason: job.status === 'FAILED' ? 'UNAVAILABLE' : null,
    result:
      job.status === 'SUCCEEDED' ? { kind: 'TWIN', id: String(job.resultRef!.twinVersion) } : null,
    /*
      단계별 상태가 없다. TWIN_BUILD Job 이 주는 것은 stage 와 progressPercent 뿐이다
      (TwinBuildController). 예전에는 여기서 여섯 줄을 지어내고 status 를 null 로 박았는데,
      그러면 분석이 끝난 뒤에도 여섯 줄이 영영 "확인 전" 으로 남아 무엇도 알려주지 않는다.
    */
    steps: [],
  }
}
export const twinJobAdapter: JobAdapter = {
  restore: async (s, signal) => {
    const job = await twinApi.latestJob(s, signal)
    return job ? projectJob(job, s) : null
  },
  read: async (s, id, signal) => projectJob(await twinApi.job(s, id, signal), s),
  retry: async (s, id, key, signal) => {
    const accepted = await twinApi.retry(s, id, key, signal)
    if (accepted.type !== 'TWIN_BUILD' || !accepted.jobId || accepted.retryOfJobId !== id)
      throw new JobReadError('INVALID_RESPONSE')
    return {
      job: projectJob(await twinApi.job(s, accepted.jobId, signal), s),
      retryOfJobId: accepted.retryOfJobId,
    }
  },
}
