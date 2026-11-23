import { afterEach, expect, it, vi } from 'vitest'
import { transactionReviewApi } from '../api'
import { setUnauthorizedRetry } from '@/shared/api/client'

const scope = { businessId: 'biz_1', storeId: 'str_2', contextKey: 'usr_1' }
const transaction = {
  eventId: 'cfe_1',
  eventType: 'BANK_TRANSACTION',
  direction: 'OUT',
  amount: 12000,
  status: 'OBSERVED',
  occurredAt: '2026-09-01T09:00:00+09:00',
  expectedAt: null,
  category: 'UNKNOWN',
  counterparty: '박○○',
  memo: '급여',
  sourceType: 'BANK',
  sourceId: 'origin_1',
  recurringPatternId: 'rp_1',
  confidence: null,
  classificationSource: 'UNCLASSIFIED',
  needsReview: true,
  excluded: true,
  twinVersion: null,
  oneTime: false,
}
const transactionPage = (content: unknown[]) => ({
  content,
  page: {
    number: 0,
    size: 1,
    totalElements: content.length,
    totalPages: content.length ? 1 : 0,
    hasNext: false,
  },
  summary: { totalIn: 0, totalOut: 12000, unclassifiedCount: 1 },
})

afterEach(() => {
  vi.unstubAllGlobals()
  setUnauthorizedRetry(null)
})

it('uses the public transaction list path with the approved filters and cancellation signal', async () => {
  const fetcher = vi.fn().mockResolvedValue(
    Response.json({
      content: [],
      page: { number: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false },
      summary: { totalIn: 0, totalOut: 0, unclassifiedCount: 0 },
    }),
  )
  vi.stubGlobal('fetch', fetcher)
  const signal = new AbortController().signal

  await transactionReviewApi.list(
    scope,
    {
      from: '2026-06-01',
      to: '2026-09-01',
      direction: 'OUT',
      category: ['PAYROLL', 'UNKNOWN'],
      status: 'OBSERVED',
      classification: 'UNCLASSIFIED',
      excluded: false,
      keyword: '급여',
      page: 0,
      size: 20,
    },
    signal,
  )

  expect(fetcher).toHaveBeenCalledWith(
    '/api/v1/businesses/biz_1/stores/str_2/transactions?from=2026-06-01&to=2026-09-01&direction=OUT&category=PAYROLL%2CUNKNOWN&status=OBSERVED&classification=UNCLASSIFIED&excluded=false&keyword=%EA%B8%89%EC%97%AC&page=0&size=20',
    expect.objectContaining({ signal }),
  )
})

it('fetches a merchant scope before a SAME_MERCHANT patch and sends its token unchanged', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(
      Response.json({
        appliedScope: 'SAME_MERCHANT',
        matchCondition: {
          counterparty: '박○○',
          direction: 'OUT',
          storeId: 'str_2',
          periodFrom: null,
          periodTo: null,
        },
        affectedTransactionCount: 2,
        sample: [
          {
            transactionId: 'cfe_2',
            occurredAt: '2026-09-01T09:00:00+09:00',
            amount: 1000,
            category: 'UNKNOWN',
          },
        ],
        scopeToken: 'scope-token',
      }),
    )
    .mockResolvedValueOnce(
      Response.json({
        transactionId: 'cfe_1',
        category: 'PAYROLL',
        classificationSource: 'USER_INPUT',
        excluded: false,
        appliedScope: 'SAME_MERCHANT',
        affectedTransactionCount: 2,
        createdRule: null,
        memo: '확정',
        twinRebuildRequired: true,
        oneTime: false,
      }),
    )
  vi.stubGlobal('fetch', fetcher)

  const preview = await transactionReviewApi.scope(scope, 'cfe_1')
  await transactionReviewApi.update(scope, 'cfe_1', {
    category: 'PAYROLL',
    excluded: false,
    applyScope: preview.appliedScope,
    scopeToken: preview.scopeToken,
    memo: '확정',
  })

  expect(String(fetcher.mock.calls[0]?.[0])).toContain(
    '/transactions/cfe_1/classification-scope?applyScope=SAME_MERCHANT',
  )
  expect(JSON.parse(fetcher.mock.calls[1]?.[1].body as string)).toMatchObject({
    applyScope: 'SAME_MERCHANT',
    scopeToken: 'scope-token',
  })
})

it('reads one exact evidence transaction including excluded rows without an implicit date range', async () => {
  const fetcher = vi.fn().mockResolvedValue(Response.json(transactionPage([transaction])))
  vi.stubGlobal('fetch', fetcher)
  const signal = new AbortController().signal

  await expect(transactionReviewApi.exact(scope, 'cfe_1', signal)).resolves.toMatchObject({
    eventId: 'cfe_1',
    oneTime: false,
  })
  expect(fetcher).toHaveBeenCalledWith(
    '/api/v1/businesses/biz_1/stores/str_2/transactions?eventId=cfe_1&excluded=true&page=0&size=1',
    expect.objectContaining({ signal }),
  )
})

it.each([
  ['missing', []],
  ['wrong id', [{ ...transaction, eventId: 'cfe_other' }]],
  ['duplicate', [transaction, transaction]],
])('rejects an inexact evidence lookup: %s', async (_case, content) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(transactionPage(content))))
  await expect(transactionReviewApi.exact(scope, 'cfe_1')).rejects.toThrow('정확히 확인')
})

it('rejects a size-one response whose pagination metadata proves another matching row exists', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json({
        ...transactionPage([transaction]),
        page: { number: 0, size: 1, totalElements: 2, totalPages: 2, hasNext: true },
      }),
    ),
  )
  await expect(transactionReviewApi.exact(scope, 'cfe_1')).rejects.toThrow('정확히 확인')
})

it('rejects a transaction response that omits the required oneTime field', async () => {
  const { oneTime: _oneTime, ...withoutOneTime } = transaction
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(transactionPage([withoutOneTime]))))
  await expect(transactionReviewApi.exact(scope, 'cfe_1')).rejects.toThrow()
})

it('sends a one-time-only change without attaching category or exclusion defaults', async () => {
  const fetcher = vi.fn().mockResolvedValue(
    Response.json({
      transactionId: 'cfe_1',
      category: 'UNKNOWN',
      classificationSource: 'USER_INPUT',
      excluded: false,
      appliedScope: 'THIS_ONLY',
      affectedTransactionCount: 1,
      createdRule: null,
      memo: '급여',
      twinRebuildRequired: true,
      oneTime: true,
    }),
  )
  vi.stubGlobal('fetch', fetcher)

  await transactionReviewApi.update(scope, 'cfe_1', { applyScope: 'THIS_ONLY', oneTime: true })

  expect(JSON.parse(fetcher.mock.calls[0]?.[1].body as string)).toEqual({
    applyScope: 'THIS_ONLY',
    oneTime: true,
  })
  expect(String(fetcher.mock.calls[0]?.[0])).toContain('/transactions/cfe_1')
})

it('surfaces an evidence lookup transport error without substituting a fixture', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('offline')))
  await expect(transactionReviewApi.exact(scope, 'cfe_1')).rejects.toThrow('offline')
})

it('does not auto-retry a classification write after an uncertain response', async () => {
  const fetcher = vi.fn().mockRejectedValue(new TypeError('network'))
  const refresh = vi.fn().mockResolvedValue(true)
  setUnauthorizedRetry(refresh)
  vi.stubGlobal('fetch', fetcher)

  await expect(
    transactionReviewApi.update(scope, 'cfe_1', {
      excluded: true,
      excludeReason: 'PERSONAL',
      applyScope: 'THIS_ONLY',
    }),
  ).rejects.toThrow('network')
  expect(fetcher).toHaveBeenCalledOnce()
  expect(refresh).not.toHaveBeenCalled()
})

it('does not send a revert request for a non-revertible rule', async () => {
  const fetcher = vi.fn()
  vi.stubGlobal('fetch', fetcher)
  await expect(
    transactionReviewApi.revert(scope, { ruleId: 'rule_old', revertible: false }),
  ).rejects.toThrow('되돌릴 수 없습니다')
  expect(fetcher).not.toHaveBeenCalled()
})
