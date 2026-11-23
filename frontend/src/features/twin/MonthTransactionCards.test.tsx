import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { MonthTransactionCards } from './MonthTransactionCards'
import type { ObservedTransaction } from './cashflowData'
afterEach(cleanup)

const row = (
  index: number,
  direction: 'IN' | 'OUT',
  amount: number,
  category: string | null,
  displayName: string | null = null,
  date = '2026-05-15',
): ObservedTransaction => ({ id: `tx-${index}`, date, direction, amount, category, displayName })

it('groups fixed costs and settlement deposits from the frozen month with counts and totals', () => {
  render(
    <MonthTransactionCards
      month="2026-05"
      items={[
        row(1, 'OUT', 330000, 'FIXED_OPEX', '공과금'),
        row(2, 'OUT', 2190000, 'PAYROLL', '직원 급여', '2026-05-25'),
        row(3, 'OUT', 390000, 'DEBT_PRINCIPAL', '대출 원리금', '2026-05-25'),
        row(4, 'OUT', 1580000, 'RENT', '임대료', '2026-05-01'),
        row(5, 'OUT', 6346800, 'MATERIAL_COST', '식자재'),
        row(6, 'IN', 1470000, 'SALES', '배달의민족', '2026-05-27'),
        row(7, 'IN', 1090000, 'SALES', null, '2026-05-28'),
        row(8, 'IN', 500000, 'OWNER_INJECTION', '사장님 입금'),
        row(9, 'IN', 90000, null, '분류 없음'),
      ]}
    />,
  )
  const fixed = screen.getByRole('region', { name: '5월 고정비' })
  expect(within(fixed).getByText('큰 지출 4건')).toBeVisible()
  expect(within(fixed).getByText('4,490,000원')).toBeVisible()
  // 금액이 큰 순으로 놓고, 식자재비 같은 변동 지출은 고정비에 넣지 않는다.
  const fixedNames = within(fixed)
    .getAllByRole('listitem')
    .map((li) => li.textContent)
  expect(fixedNames[0]).toContain('직원 급여')
  expect(fixedNames[0]).toContain('5.25')
  expect(fixedNames[0]).toContain('-2,190,000원')
  expect(fixedNames[0]).toContain('인건비')
  expect(fixedNames.at(-1)).toContain('공과금')
  expect(within(fixed).queryByText('식자재')).not.toBeInTheDocument()
  const settled = screen.getByRole('region', { name: '5월 정산 입금' })
  expect(within(settled).getByText('입금 2건')).toBeVisible()
  expect(within(settled).getByText('2,560,000원')).toBeVisible()
  expect(within(settled).getByText('+1,470,000원')).toBeVisible()
  expect(within(settled).getByText('표시명 미제공')).toBeVisible()
  expect(within(settled).queryByText('사장님 입금')).not.toBeInTheDocument()
  expect(within(settled).queryByText('분류 없음')).not.toBeInTheDocument()
})
it('shows only the largest five rows while counting every matching transaction, and says when none exist', () => {
  render(
    <MonthTransactionCards
      month="2026-06"
      items={Array.from({ length: 7 }, (_, i) =>
        row(i, 'OUT', (i + 1) * 10000, 'FIXED_OPEX', `항목 ${i}`),
      )}
    />,
  )
  const fixed = screen.getByRole('region', { name: '6월 고정비' })
  expect(within(fixed).getByText('큰 지출 7건')).toBeVisible()
  expect(within(fixed).getByText('280,000원')).toBeVisible()
  expect(within(fixed).getAllByRole('listitem')).toHaveLength(5)
  expect(within(fixed).getByText('항목 6')).toBeVisible()
  expect(within(fixed).queryByText('항목 1')).not.toBeInTheDocument()
  expect(within(fixed).getByText(/금액이 큰 5건만 보여 드려요/)).toBeVisible()
  const settled = screen.getByRole('region', { name: '6월 정산 입금' })
  expect(within(settled).getByText('6월에 확인된 정산 입금이 없어요.')).toBeVisible()
  expect(within(settled).queryByText(/입금 \d+건/)).not.toBeInTheDocument()
})
