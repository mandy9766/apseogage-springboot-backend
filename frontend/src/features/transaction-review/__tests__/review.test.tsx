import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { TransactionReview } from '../TransactionReview'

const scope = { businessId: 'biz_1', storeId: 'str_1', contextKey: 'usr_1' }
const row = {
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
  recurringPatternId: null,
  confidence: null,
  classificationSource: 'UNCLASSIFIED',
  needsReview: true,
  excluded: false,
  twinVersion: null,
  oneTime: false,
}
const list = (event = row) => ({
  content: [event],
  page: { number: 0, size: 20, totalElements: 1, totalPages: 1, hasNext: false },
  summary: { totalIn: 0, totalOut: 12000, unclassifiedCount: 1 },
})
const rules = (revertible = false) => ({
  content: [
    {
      ruleId: 'rule_1',
      counterpartyPattern: '박○○',
      category: 'PAYROLL',
      excluded: false,
      excludeReason: null,
      appliedCount: 2,
      createdBy: 'USER_INPUT',
      createdAt: '2026-09-01T09:00:00+09:00',
      revertible,
    },
  ],
  page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
})
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
function mount(scopeValue = scope) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <TransactionReview scope={scopeValue} />
    </QueryClientProvider>,
  )
}
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

it('clears the open classification dialog when the active store scope changes', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) =>
      Response.json(String(input).includes('classification-rules') ? rules() : list()),
    ),
  )
  const view = mount()
  await userEvent.setup().click(await screen.findByRole('button', { name: '분류하기' }))
  expect(screen.getByRole('dialog')).toBeInTheDocument()
  view.rerender(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <TransactionReview scope={{ ...scope, storeId: 'str_2' }} />
    </QueryClientProvider>,
  )
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  view.rerender(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <TransactionReview scope={scope} />
    </QueryClientProvider>,
  )
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
})

it('sends only the category axis for a same-merchant classification after the server scope preview', async () => {
  const fetcher = vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    if (url.includes('classification-rules')) return Response.json(rules())
    if (url.includes('classification-scope'))
      return Response.json({
        appliedScope: 'SAME_MERCHANT',
        matchCondition: {
          counterparty: '박○○',
          direction: 'OUT',
          storeId: 'str_1',
          periodFrom: null,
          periodTo: null,
        },
        affectedTransactionCount: 2,
        sample: [],
        scopeToken: 'scope_1',
      })
    if (init?.method === 'PATCH')
      return Response.json({
        transactionId: 'cfe_1',
        category: 'PAYROLL',
        classificationSource: 'USER_INPUT',
        excluded: false,
        appliedScope: 'SAME_MERCHANT',
        affectedTransactionCount: 2,
        createdRule: null,
        memo: null,
        twinRebuildRequired: false,
        oneTime: false,
      })
    return Response.json(list())
  })
  vi.stubGlobal('fetch', fetcher)
  mount()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: '분류하기' }))
  await user.click(screen.getByRole('button', { name: /인건비/ }))
  await user.click(screen.getByRole('button', { name: '모두 변경' }))
  await user.click(await screen.findByRole('button', { name: '2건 모두 변경' }))
  await waitFor(() =>
    expect(
      fetcher.mock.calls.some(([, init]) => (init as RequestInit | undefined)?.method === 'PATCH'),
    ).toBe(true),
  )
  const patch = fetcher.mock.calls.find(
    ([, init]) => (init as RequestInit | undefined)?.method === 'PATCH',
  )?.[1] as RequestInit
  expect(JSON.parse(patch.body as string)).toEqual({
    category: 'PAYROLL',
    applyScope: 'SAME_MERCHANT',
    scopeToken: 'scope_1',
  })
})

it('guards same-tick preview clicks with one in-flight request', async () => {
  const preview = deferred<Response>()
  let previews = 0
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('classification-rules')) return Response.json(rules())
      if (url.includes('classification-scope')) {
        previews += 1
        return preview.promise
      }
      return Response.json(list())
    }),
  )
  mount()
  await userEvent.click(await screen.findByRole('button', { name: '분류하기' }))
  const button = screen.getByRole('button', { name: '모두 변경' })
  fireEvent.click(button)
  fireEvent.click(button)
  expect(previews).toBe(1)
  preview.resolve(
    Response.json({
      appliedScope: 'SAME_MERCHANT',
      matchCondition: {
        counterparty: '박○○',
        direction: 'OUT',
        storeId: 'str_1',
        periodFrom: null,
        periodTo: null,
      },
      affectedTransactionCount: 2,
      sample: [],
      scopeToken: 'scope_1',
    }),
  )
  expect(await screen.findByText(/출금 2건에 적용합니다/)).toBeInTheDocument()
})

it('clears an old scope token and blocks merchant save while a replacement preview is pending', async () => {
  const replacement = deferred<Response>()
  let previews = 0
  let patches = 0
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('classification-rules')) return Response.json(rules())
      if (url.includes('classification-scope')) {
        previews += 1
        if (previews === 2) return replacement.promise
        return Response.json({
          appliedScope: 'SAME_MERCHANT',
          matchCondition: {
            counterparty: '박○○',
            direction: 'OUT',
            storeId: 'str_1',
            periodFrom: null,
            periodTo: null,
          },
          affectedTransactionCount: 2,
          sample: [],
          scopeToken: 'old-token',
        })
      }
      if (init?.method === 'PATCH') {
        patches += 1
        return Response.json(
          { code: 'CLASSIFICATION_SCOPE_CHANGED', message: '범위 변경', requestId: 'r' },
          { status: 409 },
        )
      }
      return Response.json(list())
    }),
  )
  mount()
  await userEvent.click(await screen.findByRole('button', { name: '분류하기' }))
  await userEvent.click(screen.getByRole('button', { name: /인건비/ }))
  await userEvent.click(screen.getByRole('button', { name: '모두 변경' }))
  expect(await screen.findByText(/출금 2건에 적용합니다/)).toBeInTheDocument()

  await userEvent.click(screen.getByRole('button', { name: '2건 모두 변경' }))
  await screen.findByText(/적용 대상이 변경되었습니다/)
  await userEvent.click(screen.getByRole('button', { name: '모두 변경' }))
  const save = screen.getByRole('button', { name: '대상 확인 중' })
  expect(save).toBeDisabled()
  fireEvent.click(save)
  expect(patches).toBe(1)

  replacement.resolve(
    Response.json({
      appliedScope: 'SAME_MERCHANT',
      matchCondition: {
        counterparty: '박○○',
        direction: 'OUT',
        storeId: 'str_1',
        periodFrom: null,
        periodTo: null,
      },
      affectedTransactionCount: 3,
      sample: [],
      scopeToken: 'new-token',
    }),
  )
  expect(await screen.findByText(/출금 3건에 적용합니다/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '3건 모두 변경' })).toBeEnabled()
})

it('guards duplicate category saves and locks close while saving', async () => {
  const saving = deferred<Response>()
  let patches = 0
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH') {
        patches += 1
        return saving.promise
      }
      return Response.json(String(input).includes('classification-rules') ? rules() : list())
    }),
  )
  mount()
  await userEvent.click(await screen.findByRole('button', { name: '분류하기' }))
  await userEvent.click(screen.getByRole('button', { name: /인건비/ }))
  const save = screen.getByRole('button', { name: '이번 거래만 변경' })
  fireEvent.click(save)
  fireEvent.click(save)
  expect(patches).toBe(1)
  expect(screen.getByRole('button', { name: '닫기' })).toBeDisabled()
  saving.resolve(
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
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
})

it('discards a late save result after the active store changes', async () => {
  const saving = deferred<Response>()
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      if (init?.method === 'PATCH') return saving.promise
      return Response.json(String(input).includes('classification-rules') ? rules() : list())
    }),
  )
  const view = mount()
  await userEvent.click(await screen.findByRole('button', { name: '분류하기' }))
  await userEvent.click(screen.getByRole('button', { name: /인건비/ }))
  await userEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))
  view.rerender(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <TransactionReview scope={{ ...scope, storeId: 'str_2' }} />
    </QueryClientProvider>,
  )
  saving.resolve(
    Response.json({
      transactionId: 'cfe_1',
      category: 'PAYROLL',
      classificationSource: 'USER_INPUT',
      excluded: false,
      appliedScope: 'THIS_ONLY',
      affectedTransactionCount: 1,
      createdRule: null,
      memo: '급여',
      twinRebuildRequired: false,
      oneTime: false,
    }),
  )
  await waitFor(() => expect(screen.queryByText(/1건을 저장했습니다/)).not.toBeInTheDocument())
})

it('keeps inputs and requires a renewed preview after scope-change conflict without resubmitting', async () => {
  let scopes = 0
  let patches = 0
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.includes('classification-rules')) return Response.json(rules())
      if (url.includes('classification-scope')) {
        scopes += 1
        return Response.json({
          appliedScope: 'SAME_MERCHANT',
          matchCondition: {
            counterparty: '박○○',
            direction: 'OUT',
            storeId: 'str_1',
            periodFrom: null,
            periodTo: null,
          },
          affectedTransactionCount: 2,
          sample: [],
          scopeToken: `scope_${scopes}`,
        })
      }
      if (init?.method === 'PATCH') {
        patches += 1
        return Response.json(
          { code: 'CLASSIFICATION_SCOPE_CHANGED', message: '범위 변경', requestId: 'r' },
          { status: 409 },
        )
      }
      return Response.json(list())
    }),
  )
  mount()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: '분류하기' }))
  await user.click(screen.getByRole('button', { name: /인건비/ }))
  await user.click(screen.getByRole('button', { name: '모두 변경' }))
  await user.click(await screen.findByRole('button', { name: '2건 모두 변경' }))
  expect(await screen.findByText(/적용 대상이 변경되었습니다/)).toBeInTheDocument()
  expect(patches).toBe(1)
  await user.click(screen.getByRole('button', { name: '모두 변경' }))
  await waitFor(() => expect(scopes).toBe(2))
  expect(patches).toBe(1)
})

it('reads the list again after an uncertain write without claiming the merchant batch succeeded', async () => {
  let listCalls = 0
  const fetcher = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
    const url = String(input)
    if (url.includes('classification-rules')) return Response.json(rules())
    if (url.includes('/transactions/cfe_1') && !url.includes('classification-scope'))
      return Promise.reject(new TypeError('network'))
    listCalls += 1
    return Response.json(list())
  })
  vi.stubGlobal('fetch', fetcher)
  mount()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: '분류하기' }))
  await user.click(screen.getByRole('button', { name: /인건비/ }))
  await user.click(screen.getByRole('button', { name: '이번 거래만 변경' }))
  expect(await screen.findByText(/응답을 확인하지 못했습니다/)).toBeInTheDocument()
  await waitFor(() => expect(listCalls).toBeGreaterThan(1))
  expect(screen.queryByText(/건을 저장했습니다/)).not.toBeInTheDocument()
  const patch = fetcher.mock.calls.find(
    ([, init]) => (init as RequestInit | undefined)?.method === 'PATCH',
  )?.[1] as RequestInit
  expect(JSON.parse(patch.body as string)).toEqual({
    category: 'PAYROLL',
    applyScope: 'THIS_ONLY',
  })
})

it('shows POS payment methods in Korean instead of server codes (Spec 2026-09-26 §2)', async () => {
  const pos = (eventId: string, code: string) => ({
    ...row,
    eventId,
    eventType: 'POS_SALE',
    direction: 'IN',
    category: 'SALES',
    counterparty: null,
    memo: null,
    description: `POS 매출 ${code}`,
    sourceType: 'POS',
  })
  const rows = [
    pos('cfe_cash', 'CASH'),
    pos('cfe_card', 'CARD'),
    pos('cfe_easy', 'EASY_PAY'),
    pos('cfe_delivery', 'DELIVERY_APP'),
    pos('cfe_other', 'OTHER'),
    pos('cfe_new', 'NEW_CODE'),
  ]
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) =>
      Response.json(
        String(input).includes('classification-rules')
          ? rules()
          : { ...list(), content: rows, page: { ...list().page, totalElements: rows.length } },
      ),
    ),
  )
  mount()
  const incoming = await screen.findByRole('region', { name: '들어오는 돈' })
  for (const label of ['현금', '카드', '간편결제', '배달앱', '기타'])
    expect(await within(incoming).findByText(`POS 매출 ${label}`)).toBeInTheDocument()
  // 모르는 코드는 지어내지 않고 그대로 둔다.
  expect(within(incoming).getByText('POS 매출 NEW_CODE')).toBeInTheDocument()
  expect(screen.queryByText(/POS 매출 (CASH|CARD|EASY_PAY|DELIVERY_APP|OTHER)$/)).not.toBeInTheDocument()
})

it('says the bank source once for a bank transaction and keeps other source · type pairs', async () => {
  const settlement = { ...row, eventId: 'cfe_settle', eventType: 'SETTLEMENT', counterparty: '카드사' }
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) =>
      Response.json(
        String(input).includes('classification-rules')
          ? rules()
          : { ...list(), content: [row, settlement], page: { ...list().page, totalElements: 2 } },
      ),
    ),
  )
  mount()
  expect(await screen.findByText(/· 계좌$/)).toBeInTheDocument()
  expect(screen.getByText(/· 계좌 · 정산$/)).toBeInTheDocument()
  expect(screen.queryByText(/계좌 · 계좌 거래/)).not.toBeInTheDocument()
})
