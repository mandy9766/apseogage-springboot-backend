import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { TransactionReview } from '../TransactionReview'
import { ClassifyDialog } from '../ClassifyDialog'
import { transactionReviewApi } from '../api'
import { categoryLabels, transactionCategories } from '../model'
import type { Transaction } from '../model'

const scope = { businessId: 'biz_1', storeId: 'str_1', contextKey: 'usr_1' }
const row: Transaction = {
  eventId: 'out_1',
  eventType: 'BANK_TRANSACTION',
  direction: 'OUT',
  amount: 12000,
  status: 'OBSERVED',
  occurredAt: '2026-09-01T09:00:00+09:00',
  expectedAt: null,
  category: 'PAYROLL',
  counterparty: '급여 거래처',
  memo: '보존할 메모',
  sourceType: 'BANK',
  sourceId: null,
  recurringPatternId: null,
  confidence: null,
  classificationSource: 'USER_INPUT',
  needsReview: false,
  excluded: false,
  twinVersion: null,
  oneTime: true,
}
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

it('checks the server batch scope even when the list has no display counterparty', async () => {
  const preview = vi.spyOn(transactionReviewApi, 'scope').mockResolvedValue({
    appliedScope: 'SAME_MERCHANT', affectedTransactionCount: 2, scopeToken: 'checked-scope',
    matchCondition: { counterparty: '확인된 거래처', direction: 'OUT', storeId: scope.storeId, periodFrom: null, periodTo: null },
    sample: [],
  })
  const update = vi.spyOn(transactionReviewApi, 'update').mockResolvedValue({
    transactionId: row.eventId, category: 'PAYROLL', classificationSource: 'USER_INPUT',
    excluded: false, appliedScope: 'SAME_MERCHANT', affectedTransactionCount: 2,
    createdRule: null, memo: null, twinRebuildRequired: true, oneTime: false,
  })
  render(<ClassifyDialog scope={scope} row={{ ...row, counterparty: null }} onClose={vi.fn()} onSaved={vi.fn()} onUncertain={vi.fn()} />)
  await userEvent.click(screen.getByRole('button', { name: '모두 변경' }))
  expect(preview).toHaveBeenCalledWith(scope, row.eventId)
  expect(update).not.toHaveBeenCalled()
  await userEvent.click(await screen.findByRole('button', { name: '2건 모두 변경' }))
  expect(update).toHaveBeenCalledWith(scope, row.eventId, { applyScope: 'SAME_MERCHANT', category: 'PAYROLL', scopeToken: 'checked-scope' })
})

it('offers an explicit single-row save when the server cannot identify a merchant', async () => {
  vi.spyOn(transactionReviewApi, 'scope').mockResolvedValue({
    appliedScope: 'THIS_ONLY', affectedTransactionCount: 1, scopeToken: 'one',
    matchCondition: { counterparty: null, direction: 'OUT', storeId: scope.storeId, periodFrom: null, periodTo: null }, sample: [],
  })
  const update = vi.spyOn(transactionReviewApi, 'update').mockResolvedValue({
    transactionId: row.eventId, category: 'PAYROLL', classificationSource: 'USER_INPUT', excluded: false,
    appliedScope: 'THIS_ONLY', affectedTransactionCount: 1, createdRule: null, memo: null, twinRebuildRequired: true, oneTime: false,
  })
  render(<ClassifyDialog scope={scope} row={{ ...row, counterparty: null }} onClose={vi.fn()} onSaved={vi.fn()} onUncertain={vi.fn()} />)
  await userEvent.click(screen.getByRole('button', { name: '모두 변경' }))
  await userEvent.click(await screen.findByRole('button', { name: '선택한 1건 변경' }))
  expect(update).toHaveBeenCalledWith(scope, row.eventId, { applyScope: 'THIS_ONLY', category: 'PAYROLL' })
})

it('shows every category immediately and removes the extra classification controls', () => {
  render(
    <ClassifyDialog
      scope={scope}
      row={row}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onUncertain={vi.fn()}
    />,
  )
  for (const category of transactionCategories)
    expect(screen.getByRole('button', { name: categoryLabels[category] })).toBeVisible()
  expect(screen.queryByRole('button', { name: '다른 분류' })).not.toBeInTheDocument()
  expect(screen.queryByText('분류 제안')).not.toBeInTheDocument()
  expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
})

it('confirms the selected category without overwriting hidden transaction metadata', async () => {
  const update = vi
    .spyOn(transactionReviewApi, 'update')
    .mockResolvedValue({
      transactionId: row.eventId,
      category: 'PAYROLL',
      classificationSource: 'USER_INPUT',
      excluded: false,
      appliedScope: 'THIS_ONLY',
      affectedTransactionCount: 1,
      createdRule: null,
      memo: row.memo,
      twinRebuildRequired: true,
      oneTime: true,
    })
  render(
    <ClassifyDialog
      scope={scope}
      row={row}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onUncertain={vi.fn()}
    />,
  )
  await userEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))
  expect(update).toHaveBeenCalledWith(scope, row.eventId, {
    category: 'PAYROLL',
    applyScope: 'THIS_ONLY',
  })
})

it('queries and pages inflows independently while keeping the outflow visible', async () => {
  const list = vi
    .spyOn(transactionReviewApi, 'list')
    .mockImplementation(async (_scope, filters) => {
      const content =
        filters.direction === 'IN'
          ? [
              {
                ...row,
                eventId: `in_${filters.page}`,
                counterparty: `입금 ${filters.page}`,
                direction: 'IN' as const,
                category: 'SALES' as const,
              },
            ]
          : filters.direction === 'OUT'
            ? [row]
            : []
      return {
        content,
        page: {
          number: filters.page,
          size: filters.size,
          totalElements: filters.direction === 'IN' ? 21 : content.length,
          totalPages: filters.direction === 'IN' ? 2 : 1,
          hasNext: filters.direction === 'IN' && filters.page === 0,
        },
        summary: { totalIn: 24000, totalOut: 12000, unclassifiedCount: 0 },
      }
    })
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <TransactionReview scope={scope} />
    </QueryClientProvider>,
  )
  expect(await screen.findByText('급여 거래처')).toBeVisible()
  expect(screen.queryByText('해당 거래가 없습니다.')).not.toBeInTheDocument()
  expect(screen.getByLabelText('비용 성격: 인건비')).toBeVisible()
  expect(screen.getByText('급여 거래처').parentElement).toContainElement(
    screen.getByLabelText('비용 성격: 인건비'),
  )
  const inflow = screen.getByRole('region', { name: '들어오는 돈' })
  await userEvent.click(within(inflow).getByRole('button', { name: /다음/ }))
  expect(await screen.findByText('입금 1')).toBeVisible()
  expect(screen.getByText('급여 거래처')).toBeVisible()
  expect(
    list.mock.calls.filter(([, f]) => f.direction === 'OUT').every(([, f]) => f.page === 0),
  ).toBe(true)
  expect(screen.queryByText('반복 거래')).not.toBeInTheDocument()
  expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
})
