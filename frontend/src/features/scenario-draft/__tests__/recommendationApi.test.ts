import { afterEach, expect, it, vi } from 'vitest'
import { recommendationApi } from '../recommendationApi'
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const draft = { scenarioId: 'scn_1', scenarioVersion: 2, twinVersion: 3 }
const policy = {
  profileType: 'KEEP_RESERVE',
  reserveRatio: 0.3,
  basis: 'BASELINE_REVENUE',
  targetMetric: 'MONTH_END_CASH_BALANCE',
  policyVersion: 'V6_20260908',
}
const approval = {
  source: {
    scenarioVersion: 2,
    twinVersion: 3,
    engineVersion: 'engine-v1',
    policyVersion: 'V6_20260908',
  },
  operatingPolicy: policy,
  moves: [
    {
      cardId: 'card_1',
      scheduleMode: 'AUTO_PLACED',
      executionMonths: ['2026-10', '2026-12'],
      allowedMonths: ['2026-10', '2026-12'],
      runDurationMonths: 1,
    },
  ],
}
afterEach(() => vi.unstubAllGlobals())
it('uses scoped result and frozen full approval', async () => {
  const fetch = vi.fn(async (_url: string) =>
    Response.json({
      optimizationId: 'opt_1',
      scenarioId: 'scn_1',
      scenarioVersion: 2,
      twinVersion: 3,
      resultState: 'OPTIMAL',
      feasible: true,
      plans: [{ planId: 'cand_1', perspective: 'KEEP_RESERVE', approval }],
    }),
  )
  vi.stubGlobal('fetch', fetch)
  const result = await recommendationApi.result(scope, draft, 'opt_1', new AbortController().signal)
  expect(fetch.mock.calls[0]![0]).toContain('/businesses/biz_1/stores/str_1/optimizations/opt_1')
  expect(result.plans[0]!.approval!.moves[0]!.executionMonths).toEqual(['2026-10', '2026-12'])
})
it('accepts reused 200 as Job preserving key and versions', async () => {
  const fetch = vi.fn(async (_url: string, _init?: RequestInit) =>
    Response.json({ jobId: 'job_1', type: 'OPTIMIZATION', status: 'RUNNING' }),
  )
  vi.stubGlobal('fetch', fetch)
  expect(
    await recommendationApi.start(
      scope,
      draft,
      policy as never,
      'fixed-key',
      new AbortController().signal,
    ),
  ).toEqual({ jobId: 'job_1' })
  const init = fetch.mock.calls[0]![1]!
  expect(new Headers(init.headers).get('Idempotency-Key')).toBe('fixed-key')
  expect(JSON.parse(String(init.body))).toMatchObject({
    autoPlace: true,
    expectedScenarioVersion: 2,
    expectedTwinVersion: 3,
  })
})
it('rejects wrong source', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({
        optimizationId: 'opt_1',
        scenarioId: 'other',
        scenarioVersion: 2,
        twinVersion: 3,
        resultState: 'OPTIMAL',
        feasible: true,
        plans: [],
      }),
    ),
  )
  await expect(
    recommendationApi.result(scope, draft, 'opt_1', new AbortController().signal),
  ).rejects.toThrow()
})
it('keeps legacy missing approval unavailable and INFEASIBLE normal', async () => {
  for (const feasible of [true, false]) {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        Response.json({
          optimizationId: 'opt_1',
          scenarioId: 'scn_1',
          scenarioVersion: 2,
          twinVersion: 3,
          resultState: feasible ? 'OPTIMAL' : 'INFEASIBLE',
          feasible,
          plans: feasible ? [{ planId: 'cand_1', perspective: 'KEEP_RESERVE' }] : [],
        }),
      ),
    )
    const result = await recommendationApi.result(
      scope,
      draft,
      'opt_1',
      new AbortController().signal,
    )
    expect(result.feasible).toBe(feasible)
    if (feasible) expect(result.plans[0]!.approval).toBeNull()
  }
})

it('accepts MAX_REVENUE wire policy with omitted nullable ratio', async () => {
  const { reserveRatio: _ratio, ...maxPolicy } = { ...policy, profileType: 'MAX_REVENUE' }
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({
        optimizationId: 'opt_1',
        scenarioId: 'scn_1',
        scenarioVersion: 2,
        twinVersion: 3,
        resultState: 'OPTIMAL',
        feasible: true,
        plans: [
          {
            planId: 'cand_1',
            perspective: 'MAX_REVENUE',
            approval: { ...approval, operatingPolicy: maxPolicy },
          },
        ],
      }),
    ),
  )
  expect(
    (await recommendationApi.result(scope, draft, 'opt_1', new AbortController().signal)).plans[0]!
      .approval!.operatingPolicy.reserveRatio,
  ).toBeNull()
})

it('accepts actual optimization Job wire fields including RUN suffix and omitted progress fields', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({
        jobId: 'job_1',
        type: 'OPTIMIZATION',
        status: 'SUCCEEDED',
        scenarioVersion: 2,
        twinVersion: 3,
        resultRef: { type: 'OPTIMIZATION_RUN', id: 'opt_1' },
        progress: { processedCount: 2 },
      }),
    ),
  )
  expect(
    (await recommendationApi.job(scope, draft, 'job_1', new AbortController().signal)).resultRef
      ?.id,
  ).toBe('opt_1')
})
