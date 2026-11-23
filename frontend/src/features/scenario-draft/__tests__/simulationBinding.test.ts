import { afterEach, expect, it, vi } from 'vitest'
import { createSimulationBinding } from '../simulationBinding'
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const draft = { scenarioId: 'scn_1', scenarioVersion: 2, twinVersion: 3, horizonMonths: 12 }
afterEach(() => vi.unstubAllGlobals())
it('submits only frozen server versions with a stable caller key and maps unknown totals without guessing progress', async () => {
  const fetchMock = vi.fn(async () =>
    Response.json({
      jobId: 'job_1',
      type: 'SIMULATION',
      status: 'QUEUED',
      scenarioVersion: 2,
      twinVersion: 3,
    }),
  )
  vi.stubGlobal('fetch', fetchMock)
  const binding = createSimulationBinding(scope, draft as never)
  const result = await binding.submit('same-key', new AbortController().signal)
  expect(result.job.count).toBeNull()
  const init = (fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1]
  expect(JSON.parse(String(init.body))).toEqual({
    scenarioVersion: 2,
    twinVersion: 3,
    horizonMonths: 12,
  })
  expect(new Headers(init.headers).get('Idempotency-Key')).toBe('same-key')
})
it('rejects another input version and a wrong job response ID', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({
        jobId: 'job_other',
        type: 'SIMULATION',
        status: 'RUNNING',
        scenarioVersion: 9,
        twinVersion: 3,
      }),
    ),
  )
  const binding = createSimulationBinding(scope, draft as never)
  await expect(
    binding.adapter.read(binding.scope, 'job_1', new AbortController().signal),
  ).rejects.toThrow()
})
it('keeps omitted server progress totals unknown and rejects another business', async () => {
  const binding = createSimulationBinding(scope, draft as never)
  const response = {
    jobId: 'job_1',
    type: 'SIMULATION',
    status: 'RUNNING',
    scenarioVersion: 2,
    twinVersion: 3,
    businessId: 'biz_1',
    progress: { stage: 'CALCULATING', unit: 'PERIOD', processedCount: 2 },
  }
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => Response.json(response)),
  )
  expect(
    (await binding.adapter.read(binding.scope, 'job_1', new AbortController().signal)).count?.total,
  ).toBeNull()
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => Response.json({ ...response, businessId: 'biz_other' })),
  )
  await expect(
    binding.adapter.read(binding.scope, 'job_1', new AbortController().signal),
  ).rejects.toThrow()
})
