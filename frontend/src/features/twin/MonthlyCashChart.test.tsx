import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { MonthlyCashChart } from './MonthlyCashChart'

afterEach(cleanup)
it('floors ten-thousand-won labels without rounding up', () => {
  render(<MonthlyCashChart months={[{ month: '2026-09', cashIn: 21338999 }]} onSelect={() => {}} />)
  expect(screen.getByText('2,133')).toBeVisible()
  expect(screen.queryByText(/평균/)).not.toBeInTheDocument()
  expect(screen.queryByText('2,133.9')).not.toBeInTheDocument()
})
it('shows observed extrema and opens the selected month', () => {
  const select = vi.fn()
  render(
    <MonthlyCashChart
      months={[
        { month: '2026-07', cashIn: 100000 },
        { month: '2026-08', cashIn: null },
        { month: '2026-09', cashIn: 300000 },
      ]}
      baseMonth="2026-09"
      onSelect={select}
    />,
  )
  expect(screen.getByText('최고')).toBeInTheDocument()
  expect(screen.getByText('최저')).toBeInTheDocument()
  expect(screen.getByText('자료 부족')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '2026-07 돈 흐름 보기' }))
  expect(select).toHaveBeenCalledWith('2026-07')
})
it('does not label the latest historical month as this month or fabricate missing values', () => {
  render(
    <MonthlyCashChart
      months={[{ month: '2026-08', cashIn: null }]}
      baseMonth="2026-09"
      onSelect={() => {}}
    />,
  )
  expect(screen.queryByText(/이번 달|평균|최고|최저/)).not.toBeInTheDocument()
  expect(screen.getByText('자료 부족')).toBeInTheDocument()
})
it('keeps zero as a valid observation', () => {
  render(
    <MonthlyCashChart
      months={[{ month: '2026-09', cashIn: 0 }]}
      baseMonth="2026-09"
      onSelect={() => {}}
    />,
  )
  expect(screen.getByText('0')).toBeInTheDocument()
  expect(screen.queryByText('자료 부족')).not.toBeInTheDocument()
})
