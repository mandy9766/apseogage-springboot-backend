import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { ObservedCashChart } from './ObservedCashChart'
afterEach(cleanup)
it('keeps the observed monthly flow distinct from account balances and allows day inspection', () => {
  const { rerender } = render(
    <ObservedCashChart
      month="2026-08"
      rows={[
        { date: '2026-08-01', cashIn: 1000, cashOut: 0, cumulative: 1000 },
        { date: '2026-08-02', cashIn: 0, cashOut: 400, cumulative: 600 },
      ]}
    />,
  )
  const oldPoints = screen.getByRole('img').querySelector('polyline')?.getAttribute('points')
  fireEvent.click(screen.getByRole('button', { name: '1' }))
  expect(screen.getByText('8월 1일')).toBeVisible()
  expect(screen.getByText(/통장 잔액과는 달라요/)).toBeVisible()
  rerender(
    <ObservedCashChart
      month="2026-09"
      rows={[
        { date: '2026-09-01', cashIn: 0, cashOut: 100, cumulative: -100 },
        { date: '2026-09-02', cashIn: 2000, cashOut: 0, cumulative: 1900 },
      ]}
    />,
  )
  expect(
    screen
      .getByRole('img', { name: '2026-09 일별 누적 현금흐름' })
      .querySelector('polyline')
      ?.getAttribute('points'),
  ).not.toBe(oldPoints)
  expect(screen.getByText('9월 2일')).toBeVisible()
})
it('marks the lowest cumulative day with a label above the chart instead of a footnote', () => {
  render(
    <ObservedCashChart
      month="2026-05"
      rows={[
        { date: '2026-05-01', cashIn: 1000, cashOut: 0, cumulative: 1000 },
        { date: '2026-05-12', cashIn: 0, cashOut: 3706105 + 1000, cumulative: -3706105 },
        { date: '2026-05-31', cashIn: 218800, cashOut: 0, cumulative: -3487305 },
      ]}
    />,
  )
  // 프로토타입의 빨간 라벨: "가장 적게 남았던 날 / 5월 12일 · -371만원" (S15P21A308-492).
  const label = screen.getByTestId('lowest-day-label')
  expect(label).toHaveTextContent('가장 적게 남았던 날')
  expect(label).toHaveTextContent('5월 12일 · -371만원')
  expect(label.style.left).toContain('%')
  expect(screen.queryByText(/가장 적게 남은 날 2026-05-12/)).not.toBeInTheDocument()
  expect(screen.getByText('연결한 계좌 거래만 합산한 흐름으로, 통장 잔액과는 달라요.')).toBeVisible()
})
