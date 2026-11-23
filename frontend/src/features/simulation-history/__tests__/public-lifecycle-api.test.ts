import { afterEach, expect, it, vi } from 'vitest'
import {
  submitPublicReevaluation,
  activatePublicPlan,
  reevaluationJobAdapter,
} from '../public-lifecycle-api'
vi.mock('@/shared/api', () => ({ apiFetch: vi.fn(), ApiError: class extends Error {} }))
import { apiFetch } from '@/shared/api'
const scenarioId = 'scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG',
  sourceResultId = 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFG',
  jobId = 'job_01JAV8Q3M7XKPZ9WY2RTBCDEFG'
const scope = { userId: 'usr_own', businessId: 'biz_own', storeId: 'str_own' }
const source = { scenarioId, scenarioVersion: 7, sourceResultId, twinVersion: 18 }
const signal = new AbortController().signal
const reply = {
  jobId,
  status: 'QUEUED',
  scenarioId,
  scenarioVersion: 7,
  sourceResultId,
  targetTwinVersion: 18,
  reused: false,
  resultRef: null,
}
afterEach(() => vi.resetAllMocks())
it('sends immutable version and same idempotency key while preserving the saved result', async () => {
  vi.mocked(apiFetch).mockResolvedValue(reply)
  await submitPublicReevaluation(scope, source, 'same-key', signal)
  expect(apiFetch).toHaveBeenCalledWith(
    expect.stringContaining(`/${scenarioId}/reevaluate`),
    expect.objectContaining({
      method: 'POST',
      headers: { 'Idempotency-Key': 'same-key' },
      body: JSON.stringify({
        trigger: 'USER_REQUESTED',
        expectedScenarioVersion: 7,
        expectedTwinVersion: 18,
        compareWithSaved: true,
      }),
    }),
  )
})
it('rejects a receipt that substitutes another source result', async () => {
  vi.mocked(apiFetch).mockResolvedValue({
    ...reply,
    sourceResultId: 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFH',
  })
  await expect(submitPublicReevaluation(scope, source, 'same-key', signal)).rejects.toThrow(
    'mismatch',
  )
})
it('keeps observed false notification consent rather than assuming activation enables it', async () => {
  vi.mocked(apiFetch).mockResolvedValue({
    scenarioId,
    status: 'ACTIVE',
    autoReevaluationEnabled: false,
  })
  expect((await activatePublicPlan(scope, scenarioId)).autoReevaluationEnabled).toBe(false)
})
it('rejects a cross-store canonical job and accepts exact shared saved-plan scope', async () => {
  const adapter = reevaluationJobAdapter(source),
    jobScope = { ...scope, kind: 'REEVALUATION' as const, contextKey: 'receipt' }
  const job = {
    jobId,
    type: 'REEVALUATION',
    businessId: scope.businessId,
    storeId: 'str_other',
    scenarioId,
    scenarioVersion: 7,
    twinVersion: 18,
    status: 'QUEUED',
    resultRef: null,
  }
  vi.mocked(apiFetch).mockResolvedValue(job)
  await expect(adapter.read(jobScope, jobId, signal)).rejects.toThrow()
  vi.mocked(apiFetch).mockResolvedValue({ ...job, storeId: scope.storeId })
  expect((await adapter.read(jobScope, jobId, signal)).status).toBe('QUEUED')
})
it('normalizes omitted progress counters and validates retry parent from the subsequent Job detail', async () => {
  const child = 'job_01JAV8Q3M7XKPZ9WY2RTBCDEFH'
  vi.mocked(apiFetch)
    .mockResolvedValueOnce({ jobId: child })
    .mockResolvedValueOnce({
      jobId: child,
      type: 'REEVALUATION',
      ...scope,
      scenarioId,
      scenarioVersion: 7,
      twinVersion: 18,
      status: 'RUNNING',
      progress: { stage: 'PREPARING' },
      retryOfJobId: jobId,
    })
  const value = await reevaluationJobAdapter(source).retry(
    { ...scope, kind: 'REEVALUATION', contextKey: 'receipt' },
    jobId,
    'same-key',
    signal,
  )
  expect(value.retryOfJobId).toBe(jobId)
  expect(value.job.count).toBeNull()
  expect(value.job.jobId).toBe(child)
})
