import { afterEach, expect, it, vi } from 'vitest'
import { plannedCashFlowApi } from '../api'
import { setUnauthorizedRetry } from '@/shared/api/client'

const scope = { businessId: 'biz 1', storeId: 'str_2', contextKey: 'usr_1' }
const row = {
  plannedId: 'cfe_1',
  direction: 'OUT',
  amount: 120000,
  plannedAt: '2026-10-25',
  category: 'FIXED_OPEX',
  description: '월세',
  flowStatus: 'PLANNED',
  excluded: false,
  recurrence: {
    frequency: 'MONTHLY',
    interval: 1,
    dayOfMonth: 25,
    effectiveFrom: '2026-10-25',
    effectiveTo: null,
    invalidDayPolicy: 'LAST_CALENDAR_DAY',
  },
  createdAt: '2026-09-18T00:00:00Z',
  updatedAt: '2026-09-18T00:00:00Z',
} as const
const input = {
  direction: 'OUT',
  amount: 120000,
  plannedAt: '2026-10-25',
  category: 'FIXED_OPEX',
  description: '월세',
  recurrence: row.recurrence,
} as const
afterEach(() => {
  vi.unstubAllGlobals()
  setUnauthorizedRetry(null)
})

it('reads a bare planned array at the scoped public path and rejects malformed rows', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(Response.json([row]))
    .mockResolvedValueOnce(Response.json([{ ...row, amount: 1.5 }]))
  vi.stubGlobal('fetch', fetcher)
  const signal = new AbortController().signal
  expect(await plannedCashFlowApi.list(scope, signal)).toEqual([row])
  expect(fetcher.mock.calls[0]![0]).toBe(
    '/api/v1/businesses/biz%201/stores/str_2/planned-cashflows',
  )
  expect(fetcher.mock.calls[0]![1].signal).toBe(signal)
  await expect(plannedCashFlowApi.list(scope)).rejects.toThrow()
})

it('posts a complete monthly body with the caller UUID and does not auto retry writes', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(Response.json(row, { status: 201 }))
    .mockRejectedValueOnce(new TypeError('network'))
  const refresh = vi.fn().mockResolvedValue(true)
  setUnauthorizedRetry(refresh)
  vi.stubGlobal('fetch', fetcher)
  expect(
    await plannedCashFlowApi.create(scope, input, '9ef23ea0-efb1-4ef0-86ea-3205ea3456c0'),
  ).toEqual(row)
  expect(fetcher.mock.calls[0]![1].method).toBe('POST')
  expect(new Headers(fetcher.mock.calls[0]![1].headers).get('Idempotency-Key')).toBe(
    '9ef23ea0-efb1-4ef0-86ea-3205ea3456c0',
  )
  expect(JSON.parse(fetcher.mock.calls[0]![1].body)).toEqual(input)
  await expect(
    plannedCashFlowApi.create(scope, input, '9ef23ea0-efb1-4ef0-86ea-3205ea3456c0'),
  ).rejects.toThrow('network')
  expect(fetcher).toHaveBeenCalledTimes(2)
  expect(refresh).not.toHaveBeenCalled()
})

it('replaces a recurring item as a single item and deletes only after explicit invocation', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(Response.json({ ...row, recurrence: null }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', fetcher)
  await plannedCashFlowApi.update(scope, 'cfe_1', {
    direction: 'IN',
    amount: 0,
    plannedAt: '2026-11-01',
    category: 'UNKNOWN',
    description: '',
    recurrence: null,
  })
  expect(fetcher.mock.calls[0]![0]).toBe(
    '/api/v1/businesses/biz%201/stores/str_2/planned-cashflows/cfe_1',
  )
  expect(fetcher.mock.calls[0]![1].method).toBe('PATCH')
  expect(JSON.parse(fetcher.mock.calls[0]![1].body)).toEqual({
    direction: 'IN',
    amount: 0,
    plannedAt: '2026-11-01',
    category: 'UNKNOWN',
    description: '',
    recurrence: null,
  })
  await plannedCashFlowApi.remove(scope, 'cfe_1')
  expect(fetcher.mock.calls[1]![1].method).toBe('DELETE')
})

it('reads one planned resource and propagates a referenced-delete conflict', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(Response.json(row))
    .mockResolvedValueOnce(
      Response.json(
        { code: 'PLANNED_CASHFLOW_REFERENCED', message: '참조됨', requestId: 'req_1' },
        { status: 409 },
      ),
    )
  vi.stubGlobal('fetch', fetcher)
  expect(await plannedCashFlowApi.get(scope, 'cfe_1')).toEqual(row)
  expect(fetcher.mock.calls[0]![0]).toBe(
    '/api/v1/businesses/biz%201/stores/str_2/planned-cashflows/cfe_1',
  )
  await expect(plannedCashFlowApi.remove(scope, 'cfe_1')).rejects.toMatchObject({
    status: 409,
    body: { code: 'PLANNED_CASHFLOW_REFERENCED' },
  })
})
