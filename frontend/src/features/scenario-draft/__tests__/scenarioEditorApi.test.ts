import { afterEach, expect, it, vi } from 'vitest'
import { scenarioEditorApi } from '../scenarioEditorApi'
const scope = { userId: 'usr_1', businessId: 'biz_1', storeId: 'str_1' }
const detail = {
  scenarioId: 'scn_1',
  name: '내 계획',
  status: 'DRAFT',
  scenarioVersion: 2,
  twinVersion: 3,
  horizonMonths: 12,
  cards: [],
  operatingPolicy: null,
}
afterEach(() => vi.unstubAllGlobals())
it('loads the current own draft and requires complete detail with ETag', async () => {
  const fetchMock = vi.fn(async (url: string) =>
    url.includes('?')
      ? Response.json({
          content: [{ scenarioId: 'scn_1' }],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
        })
      : Response.json(detail, { headers: { ETag: '"2"' } }),
  )
  vi.stubGlobal('fetch', fetchMock)
  const result = await scenarioEditorApi.resume(scope, new AbortController().signal)
  expect(result?.scenarioId).toBe('scn_1')
  expect(result?.etag).toBe('"2"')
  expect(fetchMock.mock.calls[0]![0]).toContain('status=DRAFT')
})
it('does not silently choose among multiple drafts or accept a wrong detail ID', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      Response.json({ ...detail, scenarioId: 'scn_other' }, { headers: { ETag: '"2"' } }),
    ),
  )
  await expect(
    scenarioEditorApi.detail(scope, 'scn_1', new AbortController().signal),
  ).rejects.toThrow()
})
it('creates with stable caller idempotency key and explicit Twin version', async () => {
  const fetchMock = vi.fn(async () =>
    Response.json({ ...detail, baseTwinVersion: 3 }, { headers: { ETag: '"2"' } }),
  )
  vi.stubGlobal('fetch', fetchMock)
  await scenarioEditorApi.create(
    scope,
    { name: '내 계획', baseTwinVersion: 3 },
    'same-key',
    new AbortController().signal,
  )
  const init = (fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1]
  expect(new Headers(init.headers).get('Idempotency-Key')).toBe('same-key')
  expect(JSON.parse(String(init.body))).toEqual({
    name: '내 계획',
    baseTwinVersion: 3,
    horizonMonths: 12,
  })
})
it('sends card edits with If-Match and preserves the complete effects payload', async () => {
  const fetchMock = vi.fn(async () =>
    Response.json({ cardId: 'card_1', scenarioVersion: 3 }, { headers: { ETag: '"3"' } }),
  )
  vi.stubGlobal('fetch', fetchMock)
  const effects = [{ effectId: 'eff_1', value: 15000, confirmedByUser: true }]
  await scenarioEditorApi.patchCard(
    scope,
    'scn_1',
    'card_1',
    '"2"',
    { effects },
    new AbortController().signal,
  )
  const init = (fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1]
  expect(new Headers(init.headers).get('If-Match')).toBe('"2"')
  expect(JSON.parse(String(init.body))).toEqual({ effects })
})
