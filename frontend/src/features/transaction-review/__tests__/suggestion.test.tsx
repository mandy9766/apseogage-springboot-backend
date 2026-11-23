import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { ClassifyDialog } from '../ClassifyDialog'
import { transactionReviewApi } from '../api'
import type { Transaction } from '../model'
vi.mock('../api', () => ({ transactionReviewApi: { suggest: vi.fn(), update: vi.fn() } }))
const row = {
  eventId: 'cfe_1',
  category: 'UNKNOWN',
  direction: 'OUT',
  amount: 10,
  status: 'OBSERVED',
  sourceType: 'BANK',
  eventType: 'BANK_TRANSACTION',
  excluded: false,
  oneTime: false,
  memo: null,
  counterparty: null,
  needsReview: true,
  classificationSource: 'UNCLASSIFIED',
} as Transaction
const scope = { businessId: 'biz_1', storeId: 'str_1', contextKey: 'usr_1' }
function mount() {
  return render(
    <ClassifyDialog
      scope={scope}
      row={row}
      onClose={vi.fn()}
      onSaved={vi.fn()}
      onUncertain={vi.fn()}
    />,
  )
}
afterEach(() => {
  cleanup()
  vi.clearAllMocks()
})

it('removes the proposal panel without requesting AI suggestions', () => {
  mount()
  expect(screen.queryByRole('button', { name: '분류 제안 확인' })).not.toBeInTheDocument()
  expect(transactionReviewApi.suggest).not.toHaveBeenCalled()
  expect(screen.getByRole('button', { name: /인건비/ })).toBeEnabled()
})
it('requires a category choice for an unclassified transaction', () => {
  mount()
  fireEvent.click(screen.getByRole('button', { name: '이번 거래만 변경' }))
  expect(screen.getByText('적용할 분류를 선택해 주세요.')).toBeInTheDocument()
  expect(transactionReviewApi.update).not.toHaveBeenCalled()
})
it('allows a scope lookup without treating the missing display name as a batch decision', () => {
  mount()
  expect(screen.getByRole('button', { name: '모두 변경' })).toBeEnabled()
  expect(transactionReviewApi.update).not.toHaveBeenCalled()
})
