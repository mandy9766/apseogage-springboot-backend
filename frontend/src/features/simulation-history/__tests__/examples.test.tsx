import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { ExampleHistory, exampleHistory } from '../ExampleHistory'
import { validateHistory } from '../model'

afterEach(cleanup)
it('shows five clearly separated prototype examples with the saved and current minimum values', async () => {
  validateHistory(exampleHistory, exampleHistory)
  render(<ExampleHistory />)
  expect(screen.getByText(/내 가게에 저장한 계획과 별개/)).toBeInTheDocument()
  expect(await screen.findAllByRole('button', { name: /계획 선택:/ })).toHaveLength(5)
  const row = screen.getByRole('button', { name: /계획 선택: 9월 채용/ })
  expect(within(row).getByText('-124만원')).toBeInTheDocument()
  expect(within(row).getByText('720만원')).toBeInTheDocument()
  expect(within(row).getByText('+844만원')).toBeInTheDocument()
})
it('opens schedules locally and filters examples without making any network request', async () => {
  const fetchSpy = vi.spyOn(globalThis, 'fetch')
  try {
    render(<ExampleHistory />)
    expect(screen.queryByRole('region', { name: '선택한 계획' })).not.toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: /계획 선택: 11월 채용/ }))
    expect(screen.getByRole('region', { name: '실행 일정' })).toBeInTheDocument()
    expect(
      screen.queryByRole('button', {
        name: /이 계획을 목표로|리포트 상세보기|최근 결과 보기|새 계획 만들기/,
      }),
    ).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '2026 상반기' }))
    expect(screen.getAllByRole('button', { name: /계획 선택:/ })).toHaveLength(1)
    expect(screen.getByRole('button', { name: /성수기 알바 2명/ })).toBeInTheDocument()
    expect(fetchSpy).not.toHaveBeenCalled()
  } finally {
    fetchSpy.mockRestore()
  }
})
