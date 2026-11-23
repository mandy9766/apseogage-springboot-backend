import { afterEach, expect, it, vi } from 'vitest'
import { settlementApi } from './api'
import { setAccessTokenProvider } from '@/shared/api/client'

const scope = { userId: 'usr_a', businessId: 'biz_a', storeId: 'str_a' }
const empty = {
  content: [],
  summary: { expectedTotal: 0, depositedTotal: 0, unmatchedCount: 0, averageLagDays: null },
}
afterEach(() => {
  vi.unstubAllGlobals()
  setAccessTokenProvider(() => null)
})
it('uses authenticated public routes and preserves unknown lag rather than zero', async () => {
  setAccessTokenProvider(() => 'test-token')
  const transport = vi.fn().mockResolvedValue(new Response(JSON.stringify(empty)))
  vi.stubGlobal('fetch', transport)
  expect(
    (await settlementApi.settlements(scope, { from: '2026-09-01', platform: 'CARD' })).summary
      .averageLagDays,
  ).toBeNull()
  expect(transport.mock.calls[0]![0]).toBe(
    '/api/v1/businesses/biz_a/stores/str_a/settlements?from=2026-09-01&platform=CARD',
  )
  expect(new Headers(transport.mock.calls[0]![1].headers).get('Authorization')).toBe(
    'Bearer test-token',
  )
})
it('rejects malformed success and unsafe money', async () => {
  for (const payload of [
    { content: [] },
    { ...empty, summary: { ...empty.summary, expectedTotal: 9007199254740992 } },
  ]) {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(payload))))
    await expect(settlementApi.settlements(scope, {})).rejects.toThrow()
  }
})
it('retains the supplied mutation key and accepts an unlinked receipt replay', async () => {
  const transport = vi.fn().mockResolvedValue(
    new Response(
      JSON.stringify({
        reconciliationId: 'rcn_one',
        status: 'UNMATCHED',
        diffAmount: -100,
        lagDays: 3,
        twinRebuildRequired: true,
      }),
    ),
  )
  vi.stubGlobal('fetch', transport)
  const result = await settlementApi.link(
    scope,
    { expectedEventId: 'cfe_e', depositEventId: 'cfe_d' },
    'test-key',
  )
  expect(result.status).toBe('UNMATCHED')
  expect(new Headers(transport.mock.calls[0]![1].headers).get('Idempotency-Key')).toBe('test-key')
  expect(transport.mock.calls[0]![1].body).toBe(
    '{"expectedEventId":"cfe_e","depositEventId":"cfe_d"}',
  )
})
it('requires an actual 204 for unlink instead of treating any JSON success as deletion', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 200 })))
  await expect(settlementApi.unlink(scope, 'rcn_one')).rejects.toThrow()
})
