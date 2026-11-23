import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { ScheduledCards } from './ScheduledCards'
import { DiagnosticCostChart } from './DiagnosticCostChart'
import {
  daysBetween,
  daysLeftLabel,
  recurringRows,
  replacedPatternIds,
  scheduledName,
  scheduledSubtitle,
  shortDate,
} from './scheduledView'

afterEach(cleanup)

it('computes calendar-day differences and labels without time-of-day drift', () => {
  expect(daysBetween('2026-09-16', '2026-09-29')).toBe(13)
  expect(daysBetween('2026-09-16', '2026-10-01')).toBe(15)
  expect(daysBetween('2026-09-16', '2026-09-14')).toBe(-2)
  expect(shortDate('2026-08-05')).toBe('8.5')
  expect(daysLeftLabel(0)).toBe('오늘')
  expect(daysLeftLabel(23)).toBe('23일 뒤')
})

it('prefers the frozen description, then display name, then the category label', () => {
  expect(
    scheduledName({ source: 'USER', direction: 'OUT', category: 'MATERIAL_COST', description: '9월 원두 발주대금', displayName: '○○커피로스터스' }),
  ).toBe('9월 원두 발주대금')
  expect(
    scheduledName({ source: 'USER', direction: 'OUT', category: 'MATERIAL_COST', description: '  ', displayName: '○○커피로스터스' }),
  ).toBe('○○커피로스터스')
  expect(scheduledName({ source: 'USER', direction: 'OUT', category: 'MATERIAL_COST', description: null, displayName: null })).toBe('식자재비')
  // 정산 예정의 설명은 "정산 예정 CARD 날짜" 형식이라 이름으로 쓰지 않고 결제 채널로 정한다.
  expect(
    scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN', description: '정산 예정 CARD 2026-09-25', paymentChannel: 'CARD' }),
  ).toBe('카드 매출 정산')
})

it('names POS settlement expectations by payment channel instead of showing them as unclassified', () => {
  expect(scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN', paymentChannel: 'CARD' })).toBe('카드 매출 정산')
  expect(scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN', paymentChannel: 'DELIVERY' })).toBe('배달 매출 정산')
  expect(scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN', paymentChannel: 'EASY_PAY' })).toBe('간편결제 정산')
  // 채널을 모르는 옛 버전은 카드라고 단정하지 않는다.
  expect(scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN' })).toBe('매출 정산')
  expect(scheduledName({ source: 'POS', direction: 'IN', category: 'UNKNOWN', paymentChannel: 'SOMETHING_NEW' })).toBe('매출 정산')
  expect(scheduledName({ source: 'USER', direction: 'IN', category: 'UNKNOWN' })).toBe('미분류')
  expect(scheduledName({ source: 'POS', direction: 'OUT', category: 'FIXED_OPEX' })).toBe('고정비')
  expect(scheduledName({ source: 'USER', direction: 'OUT' })).toBe('기타')
})

it('shows a subtitle only when reconciliation still needs attention', () => {
  expect(scheduledSubtitle('UNMATCHED')).toBeUndefined()
  expect(scheduledSubtitle('PENDING')).toBe('정산 확인 필요')
  expect(scheduledSubtitle(undefined)).toBe('정산 확인 필요')
})

it('renders two cards with signed sums and the original row wording', () => {
  render(
    <ScheduledCards
      baseDate="2026-08-02"
      rows={[
        {
          scheduledCashflowId: 'out-1',
          direction: 'OUT',
          category: 'FIXED_OPEX',
          amount: 380000,
          expectedAt: '2026-08-14T15:00:00Z',
          source: 'USER_INPUT',
          reconciliationStatus: 'UNMATCHED',
        },
        {
          scheduledCashflowId: 'out-2',
          direction: 'OUT',
          category: 'PAYROLL',
          amount: 2500000,
          expectedAt: '2026-08-24T15:00:00Z',
          source: 'FINANCIAL_DATA',
          reconciliationStatus: 'UNMATCHED',
        },
        {
          scheduledCashflowId: 'in-1',
          direction: 'IN',
          category: 'UNKNOWN',
          amount: 1680000,
          expectedAt: '2026-08-26T15:00:00Z',
          source: 'POS',
          reconciliationStatus: 'PENDING',
          paymentChannel: 'CARD',
        },
        {
          scheduledCashflowId: 'in-2',
          direction: 'IN',
          category: 'SALES',
          amount: 400000,
          expectedAt: '2026-08-27T15:00:00Z',
          source: 'FINANCIAL_DATA',
          reconciliationStatus: 'DELAYED',
        },
      ]}
    />,
  )
  const out = screen.getByRole('region', { name: '앞으로 30일 나갈 돈' })
  expect(within(out).getByText('-2,880,000원')).toBeInTheDocument()
  expect(within(out).queryByText(/건$/)).not.toBeInTheDocument()
  expect(within(out).getByText('8.15')).toBeInTheDocument()
  expect(within(out).getByText('13일 뒤')).toBeInTheDocument()
  expect(within(out).getByText('고정비')).toBeInTheDocument()
  expect(within(out).queryByText(/예정 금액|정산 확인/)).not.toBeInTheDocument()
  expect(within(out).getByText('-380,000원')).toBeInTheDocument()
  expect(within(out).getByText('-2,500,000원')).toBeInTheDocument()
  expect(within(out).queryByRole('button', { name: /예정 추가/ })).not.toBeInTheDocument()

  const incoming = screen.getByRole('region', { name: '앞으로 30일 들어올 돈' })
  expect(within(incoming).getByText('+2,080,000원')).toBeInTheDocument()
  expect(within(incoming).getByText('+1,680,000원')).toBeInTheDocument()
  expect(within(incoming).getAllByText('정산 확인 필요')).toHaveLength(2)
  expect(within(incoming).queryByText(/등록된 예정 금액/)).not.toBeInTheDocument()
  expect(within(incoming).getByText('+400,000원')).toBeInTheDocument()
  expect(within(incoming).getByText('카드 매출 정산')).toBeInTheDocument()
  expect(within(incoming).queryByText('미분류')).not.toBeInTheDocument()
  expect(within(incoming).getByText('8.28')).toBeInTheDocument()
  expect(within(incoming).getByText('26일 뒤')).toBeInTheDocument()
  expect(within(incoming).queryByText(/늦어요|미정/)).not.toBeInTheDocument()
})

it('keeps the empty notes per direction and hides the sum', () => {
  render(<ScheduledCards baseDate="2026-09-16" rows={[]} />)
  expect(screen.getByText('현재 등록된 지급 예정이 없어요.')).toBeInTheDocument()
  expect(screen.getByText('현재 등록된 입금 예정이 없어요.')).toBeInTheDocument()
  expect(screen.queryByText(/원$/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /예정 추가/ })).not.toBeInTheDocument()
})

it('keeps the empty note only for a card with no registered, recurring or estimated rows', () => {
  render(
    <ScheduledCards
      baseDate="2026-09-26"
      rows={[]}
      upcomingEstimated={[
        { date: '2026-09-29', direction: 'IN', amount: 1170000, kind: 'SETTLEMENT', label: '카드·배달 정산 입금' },
      ]}
    />,
  )
  expect(screen.getByRole('region', { name: '앞으로 30일 나갈 돈' })).toHaveTextContent(
    '현재 등록된 지급 예정이 없어요.',
  )
  const incoming = screen.getByRole('region', { name: '앞으로 30일 들어올 돈' })
  expect(within(incoming).queryByText(/예정이 없어요/)).not.toBeInTheDocument()
  expect(within(incoming).getByRole('listitem')).toHaveTextContent('카드·배달 정산 입금예상')
})

// 9/26 리허설: 엔진은 대출·카드대금·보험·세금·정산을 알지만 카드가 비어 있었다 (S15P21A308-493).
it('merges engine-known upcoming items with an estimate tag, in date order, without repeating registered rows', () => {
  render(
    <ScheduledCards
      baseDate="2026-09-26"
      rows={[
        { scheduledCashflowId: 'cfe_ins', direction: 'OUT', category: 'FIXED_OPEX', amount: 560000, expectedAt: '2026-10-14T15:00:00Z', source: 'USER', reconciliationStatus: 'UNMATCHED', description: '화재보험료', displayName: null },
      ]}
      recurringOutflows={[
        { patternId: 'rp_rent', label: '망원빌딩', category: 'FIXED_OPEX', amount: 1800000, nextExpectedAt: '2026-10-01' },
      ]}
      upcomingEstimated={[
        { date: '2026-09-29', direction: 'IN', amount: 1170000, kind: 'SETTLEMENT', label: '카드·배달 정산 입금' },
        { date: '2026-10-13', direction: 'OUT', amount: 1234567, kind: 'CARD_BILL', label: '카드대금' },
        // 등록 예정(화재보험료)과 같은 날·같은 금액·같은 방향이라 한 번만 보인다.
        { date: '2026-10-15', direction: 'OUT', amount: 560000, kind: 'SCHEDULED_EXPENSE', label: '예정 지출' },
        { date: '2026-10-20', direction: 'OUT', amount: 1125000, kind: 'LOAN_REPAYMENT', label: '대출 상환' },
      ]}
    />,
  )
  const out = screen.getByRole('region', { name: '앞으로 30일 나갈 돈' })
  const outItems = within(out).getAllByRole('listitem')
  expect(outItems.map((item) => item.querySelector('b')?.textContent)).toEqual(['10.1', '10.13', '10.15', '10.20'])
  expect(outItems[1]).toHaveTextContent('카드대금예상')
  expect(outItems[1]).toHaveTextContent('-1,234,567원')
  expect(outItems[2]).toHaveTextContent('화재보험료')
  expect(within(outItems[2]!).queryByText('예상')).not.toBeInTheDocument()
  expect(outItems[3]).toHaveTextContent('대출 상환예상')
  expect(outItems[3]).toHaveTextContent('-1,125,000원')
  expect(within(out).queryByText('예정 지출')).not.toBeInTheDocument()
  expect(within(out).getAllByText('예상')).toHaveLength(2)
  expect(within(out).getByText('-4,719,567원')).toBeInTheDocument()

  const incoming = screen.getByRole('region', { name: '앞으로 30일 들어올 돈' })
  expect(within(incoming).getByRole('listitem')).toHaveTextContent('9.29')
  expect(within(incoming).getByText('예상')).toBeInTheDocument()
  expect(within(incoming).getAllByText('+1,170,000원')).toHaveLength(2)
  expect(screen.queryByRole('region', { name: /이번 달/ })).not.toBeInTheDocument()
})

it('lists categories as horizontal bars with share, amount and count', () => {
  render(
    <DiagnosticCostChart
      label="2026-09 관측 지출 구성"
      diagnostic={{
        monthlyAverageCashOut: 8330000,
        monthlyAverageCashOutByCategory: [
          { category: 'MATERIAL_COST', monthlyAverage: 3200000, transactionCount: 41 },
          { category: 'PAYROLL', monthlyAverage: 2500000, transactionCount: 2 },
        ],
      }}
    />,
  )
  const list = screen.getByRole('list', { name: '2026-09 관측 지출 구성' })
  const items = within(list).getAllByRole('listitem')
  expect(items).toHaveLength(2)
  expect(items[0]).toHaveTextContent('식자재비')
  expect(items[0]).toHaveTextContent('38%')
  expect(items[0]).toHaveTextContent('3,200,000원')
  expect(items[0]).toHaveTextContent('41건')
  expect(items[1]).toHaveTextContent('30%')
  expect(items[1]).toHaveTextContent('2건')
  const fills = list.querySelectorAll<HTMLElement>('[class*="costFill"]')
  expect(parseFloat(fills[0]!.style.width)).toBeCloseTo(38.415, 2)
  expect(parseFloat(fills[1]!.style.width)).toBeCloseTo(30.012, 2)
  expect(fills[0]!.style.background).toBe('var(--ink-900)')
  expect(fills[1]!.style.background).toBe('var(--ink-300)')
})

it('falls back to the largest item as full width when the total is unknown', () => {
  render(
    <DiagnosticCostChart
      diagnostic={{
        monthlyAverageCashOut: null,
        monthlyAverageCashOutByCategory: [
          { category: 'PAYROLL', monthlyAverage: 200, transactionCount: 1 },
          { category: 'UNKNOWN', monthlyAverage: 100, transactionCount: 3 },
        ],
      }}
    />,
  )
  const fills = document.querySelectorAll<HTMLElement>('[class*="costFill"]')
  expect(fills[0]!.style.width).toBe('100%')
  expect(fills[1]!.style.width).toBe('50%')
  expect(screen.getAllByText('비중 확인 전')).toHaveLength(2)
})

it('projects recurring outflows with a next date as estimated rows and skips replaced patterns', () => {
  const rows = recurringRows(
    [
      { patternId: 'rp_rent', label: '망원빌딩', category: 'FIXED_OPEX', amount: 1800000, nextExpectedAt: '2026-10-01' },
      { patternId: 'rp_payroll', label: null, category: 'PAYROLL', amount: null, averageAmount: 2500000, nextExpectedAt: '2026-09-25' },
      { patternId: 'rp_weekly', label: '주간 발주', category: 'MATERIAL_COST', amount: 300000, nextExpectedAt: null },
      { patternId: 'rp_replaced', label: '대출 원리금', category: 'DEBT_PRINCIPAL', amount: 450000, nextExpectedAt: '2026-09-25' },
    ],
    replacedPatternIds({ costs: [{ replacesRecurringPatternId: 'rp_replaced' }, { replacesRecurringPatternId: null }] } as never),
  )
  expect(rows.map((row) => row.key)).toEqual(['rp_rent', 'rp_payroll'])
  expect(rows[1]).toMatchObject({ name: '인건비', amount: 2500000, date: '2026-09-25', recurring: true, subtitle: '반복 지출 · 최근 평균' })
})

it('fills the outgoing card with recurring estimates, includes them in the sum, and keeps them out of incoming', () => {
  render(
    <ScheduledCards
      baseDate="2026-09-23"
      rows={[
        { scheduledCashflowId: 'out-1', direction: 'OUT', category: 'FIXED_OPEX', amount: 380000, expectedAt: '2026-09-29T15:00:00Z', source: 'USER', reconciliationStatus: 'UNMATCHED', description: '전기·수도·가스', displayName: null },
        { scheduledCashflowId: 'in-1', direction: 'IN', category: 'UNKNOWN', amount: 1170000, expectedAt: '2026-09-24T15:00:00Z', source: 'POS', reconciliationStatus: 'UNMATCHED', description: '정산 예정 DELIVERY 2026-09-23', displayName: null, paymentChannel: 'DELIVERY' },
      ]}
      recurringOutflows={[
        { patternId: 'rp_rent', label: '망원빌딩', category: 'FIXED_OPEX', amount: 1800000, nextExpectedAt: '2026-10-01' },
      ]}
      assumptions={null}
    />,
  )
  const out = screen.getByRole('region', { name: '앞으로 30일 나갈 돈' })
  const outItems = within(out).getAllByRole('listitem')
  expect(outItems).toHaveLength(2)
  expect(outItems[0]).toHaveTextContent('9.30')
  expect(outItems[0]).toHaveTextContent('전기·수도·가스')
  expect(outItems[0]).toHaveTextContent('-380,000원')
  expect(outItems[1]).toHaveTextContent('10.1')
  expect(outItems[1]).toHaveTextContent('망원빌딩')
  expect(outItems[1]).toHaveTextContent('반복 지출 · 최근 평균')
  expect(outItems[1]).toHaveTextContent('-1,800,000원')
  expect(within(out).getByText('-2,180,000원')).toBeInTheDocument()
  expect(within(out).getByText('반복 예상 1건 포함')).toBeInTheDocument()

  const incoming = screen.getByRole('region', { name: '앞으로 30일 들어올 돈' })
  expect(within(incoming).getAllByRole('listitem')).toHaveLength(1)
  expect(within(incoming).getByText('배달 매출 정산')).toBeInTheDocument()
  expect(within(incoming).queryByText(/반복/)).not.toBeInTheDocument()
  expect(within(incoming).getAllByText('+1,170,000원')).toHaveLength(2)
})
