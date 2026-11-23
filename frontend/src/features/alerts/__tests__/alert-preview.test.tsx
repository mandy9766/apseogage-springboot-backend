import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { Alert } from '../api'
import { AlertPreviewCard } from '../AlertPreviewCard'

afterEach(cleanup)
const alert: Alert = {
  alertId: 'alt_sales', type: 'SALES_DROP', severity: 'WARNING',
  title: '매출이 평소보다 줄었어요', body: '', changeRate: -0.429,
  causeEventIds: [], relatedRef: null, dedupKey: 'sales', read: false,
  createdAt: '2026-09-25T16:55:00Z',
}

it('shows a blue downward change even when the alert is important and opens its real id', () => {
  const onOpen = vi.fn()
  render(<AlertPreviewCard alert={alert} onOpen={onOpen} />)
  expect(screen.getByText('↓')).toHaveStyle({ background: '#1B62D4' })
  expect(screen.getByText('-42.9%')).toHaveStyle({ color: '#1B62D4' })
  fireEvent.click(screen.getByRole('button'))
  expect(onOpen).toHaveBeenCalledWith('alt_sales')
})

it('shows the large withdrawal as a red upward change', () => {
  render(<AlertPreviewCard alert={{ ...alert, type: 'LARGE_EXPENSE', title: '한우리마트 출금이 평소보다 컸어요', changeRate: 12.71428571 }} onOpen={vi.fn()} />)
  expect(screen.getByText('↑')).toHaveStyle({ background: '#D92D20' })
  expect(screen.getByText('+1271.4%')).toHaveStyle({ color: '#D92D20' })
})

it('does not invent a change direction or rate when the source has none', () => {
  render(<AlertPreviewCard alert={{ ...alert, changeRate: undefined }} onOpen={vi.fn()} />)
  expect(screen.queryByText(/%|↑|↓/)).not.toBeInTheDocument()
  expect(screen.getByText('!')).toBeInTheDocument()
})
