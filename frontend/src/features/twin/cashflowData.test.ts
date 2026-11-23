import { expect, it, vi } from 'vitest'
import { loadMonthCosts, averageDifference } from './cashflowData'
import { twinApi } from './api'
import type { MonthDetail } from './model'

const scope = { userId: 'u', businessId: 'b', storeId: 's' }
const response = (page: number, amount: number): MonthDetail => ({
  twinVersion: 7,
  month: '2026-09',
  asOf: '2026-09-22T00:00:00Z',
  dataStatus: 'INCOMPLETE',
  page,
  size: 100,
  totalPages: 2,
  totalElements: 2,
  summary: { cashIn: 1000, cashOut: 300, netCashFlow: 700, transactionCount: 3 },
  items: [
    {
      id: null,
      date: '2026-09-12',
      direction: 'OUT',
      amount,
      category: page === 1 ? 'PAYROLL' : null,
      displayName: null,
    },
  ],
})
it('aggregates every frozen page and preserves unclassified outflows', async () => {
  const read = vi
    .spyOn(twinApi, 'month')
    .mockResolvedValueOnce(response(1, 100))
    .mockResolvedValueOnce(response(2, 200))
  try {
    const result = await loadMonthCosts(scope, 7, '2026-09', new AbortController().signal)
    expect(result.rows).toEqual([
      { category: 'UNKNOWN', monthlyAverage: 200, transactionCount: 1 },
      { category: 'PAYROLL', monthlyAverage: 100, transactionCount: 1 },
    ])
    expect(result.total).toBe(300)
    expect(read).toHaveBeenNthCalledWith(
      2,
      scope,
      7,
      '2026-09',
      'OUT',
      2,
      expect.any(AbortSignal),
      100,
    )
  } finally {
    read.mockRestore()
  }
})
it('rejects truncated or mismatched frozen pages instead of showing a partial total', async () => {
  const read = vi
    .spyOn(twinApi, 'month')
    .mockResolvedValueOnce(response(1, 100))
    .mockResolvedValueOnce({ ...response(2, 200), asOf: '2026-09-23T00:00:00Z' })
  try {
    await expect(
      loadMonthCosts(scope, 7, '2026-09', new AbortController().signal),
    ).rejects.toThrow()
  } finally {
    read.mockRestore()
  }
})
it('uses the supplied same-basis average, including zero, without replacing unknowns', () => {
  expect(averageDifference(1990000, 366250)).toBe(1623750)
  expect(averageDifference(0, 0)).toBe(0)
  expect(averageDifference(100, null)).toBeNull()
})
import { loadMonthCashflow } from './cashflowData'
it('uses selected month actual dates and all pages for daily flow and costs', async () => {
  const a = response(1, 100),
    b = response(2, 200)
  a.totalElements = b.totalElements = 2
  a.summary = b.summary = { cashIn: 100, cashOut: 200, netCashFlow: -100, transactionCount: 2 }
  a.items[0] = { ...a.items[0]!, direction: 'IN', date: '2026-09-02' }
  b.items[0]!.date = '2026-09-10'
  const read = vi.spyOn(twinApi, 'month').mockResolvedValueOnce(a).mockResolvedValueOnce(b)
  try {
    const result = await loadMonthCashflow(scope, 7, '2026-09', new AbortController().signal)
    expect(result.daily).toHaveLength(22)
    expect(result.daily[0]!.cumulative).toBe(0)
    expect(result.daily[1]!.cumulative).toBe(100)
    expect(result.daily[9]!.cumulative).toBe(-100)
    expect(result.total).toBe(200)
    expect(read).toHaveBeenLastCalledWith(
      scope,
      7,
      '2026-09',
      'ALL',
      2,
      expect.any(AbortSignal),
      100,
    )
  } finally {
    read.mockRestore()
  }
})
it('refuses a foreign month or incomplete daily evidence', async () => {
  const a = response(1, 100)
  a.items[0]!.date = '2026-08-12'
  const read = vi.spyOn(twinApi, 'month').mockResolvedValue(a)
  try {
    await expect(
      loadMonthCashflow(scope, 7, '2026-09', new AbortController().signal),
    ).rejects.toThrow()
  } finally {
    read.mockRestore()
  }
})
