import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth'
import { loadActivePlan } from '../active-plan-api'
import { activePlan, page, report, resultId, scope } from './active-plan.fixture'

beforeEach(() => useSession.setState({ accessToken: 'test-access' }))
afterEach(() => {
  vi.unstubAllGlobals()
  useSession.getState().clear()
})
function stub(rows: unknown = page(), value: unknown = report()) {
  const fetcher = vi.fn(async (url: RequestInfo | URL) =>
    Response.json(String(url).includes('/scenarios?') ? rows : value),
  )
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
const load = () => loadActivePlan(scope, new AbortController().signal)
it('loads ACTIVE only and uses its saved result and matching schedule without inventing card money', async () => {
  const fetcher = stub()
  const data = await load()
  expect(data?.report.resultId).toBe(resultId)
  expect(data?.plan.stale).toBe(true)
  expect(data?.plan.cardTimeline[0]?.completed).toBeNull()
  expect(fetcher).toHaveBeenCalledTimes(2)
  expect(String(fetcher.mock.calls[0]?.[0])).toContain('status=ACTIVE')
})
it('returns an explicit empty state without reading any result', async () => {
  const fetcher = stub(page([]))
  expect(await load()).toBeNull()
  expect(fetcher).toHaveBeenCalledTimes(1)
})
it('uses the completed latest reevaluation and validates its Twin basis', async () => {
  const latest = {
    ...activePlan().savedEvaluation,
    resultId: 'res_01JAV8Q3M7XKPZ9WY2RTBCDEFH',
    twinVersion: 4,
  }
  const fetcher = stub(page([{ ...activePlan(), latestReevaluation: latest }]), {
    ...report(),
    resultId: latest.resultId,
    resultKind: 'REEVALUATED',
    basis: { ...report().basis, twinVersion: 4 },
  })
  expect((await load())?.report.resultId).toBe(latest.resultId)
  expect(String(fetcher.mock.calls[1]?.[0])).toContain(latest.resultId)
})
it.each(['scenarioId', 'scenarioVersion', 'twinVersion', 'summary'] as const)(
  'rejects mismatched %s instead of mixing results',
  async (field) => {
    const value = report()
    if (field === 'scenarioId') value.scenarioId = 'scn_01JAV8Q3M7XKPZ9WY2RTBCDEFH'
    else if (field === 'summary') value.monthlyRisk.minimumMonthEndBalance = 1
    else value.basis[field] = 99
    stub(page(), value)
    await expect(load()).rejects.toThrow()
  },
)
it('rejects multiple ACTIVE plans and incomplete pages', async () => {
  stub(page([activePlan(), activePlan()]))
  await expect(load()).rejects.toThrow()
  stub({ ...page(), page: { ...page().page, totalElements: 2 } })
  await expect(load()).rejects.toThrow()
})
it('does not fall back to a saved result if latest lookup fails', async () => {
  const fetcher = vi.fn(async (url: RequestInfo | URL) =>
    String(url).includes('/scenarios?')
      ? Response.json(page([{ ...activePlan(), latestReevaluation: activePlan().savedEvaluation }]))
      : Response.json({ code: 'NOT_FOUND' }, { status: 404 }),
  )
  vi.stubGlobal('fetch', fetcher)
  await expect(load()).rejects.toThrow()
  expect(fetcher).toHaveBeenCalledTimes(2)
})
