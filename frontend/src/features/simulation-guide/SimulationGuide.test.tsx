import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { SimulationGuide } from './SimulationGuide'
afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
it('automatically advances while preserving a single start action and unnumbered navigation', () => {
  vi.useFakeTimers()
  const start = vi.fn()
  render(<SimulationGuide onStart={start} />)
  expect(screen.getByText('SIMULATION GUIDE')).toBeInTheDocument()
  expect(screen.queryByText('YOUR NEXT MOVE')).not.toBeInTheDocument()
  expect(screen.queryByText(/STEP|\/ 5/)).not.toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: '사용법 단계' })).not.toBeInTheDocument()
  expect(screen.queryByText(/바로 시작하기/)).not.toBeInTheDocument()
  act(() => vi.advanceTimersByTime(5000))
  expect(screen.getByRole('heading', { name: /언제부터, 얼마나/ })).toBeInTheDocument()
  for (let i = 0; i < 3; i++) fireEvent.click(screen.getByRole('button', { name: '다음 안내' }))
  expect(screen.getByRole('heading', { name: /결과를 확인하고/ })).toBeInTheDocument()
  expect(start).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(start).toHaveBeenCalledOnce()
})
it('pauses only while pressed and resumes after release outside the guide', () => {
  vi.useFakeTimers()
  render(<SimulationGuide />)
  const guide = screen.getByLabelText('시뮬레이션 사용 가이드')
  fireEvent.mouseEnter(guide)
  act(() => vi.advanceTimersByTime(5000))
  expect(screen.getByRole('heading', { name: /언제부터, 얼마나/ })).toBeVisible()
  fireEvent.pointerDown(guide, { button: 0 })
  act(() => vi.advanceTimersByTime(15000))
  expect(screen.getByRole('heading', { name: /언제부터, 얼마나/ })).toBeVisible()
  fireEvent.pointerUp(window)
  act(() => vi.advanceTimersByTime(5000))
  expect(screen.getByRole('heading', { name: /우리 가게에 맞는/ })).toBeVisible()
  fireEvent.pointerDown(guide, { button: 0 })
  fireEvent.pointerCancel(window)
  act(() => vi.advanceTimersByTime(5000))
  expect(screen.getByRole('heading', { name: /달력에 놓고/ })).toBeVisible()
})
it('review returns to editing without creating a plan', () => {
  const close = vi.fn(),
    start = vi.fn()
  render(<SimulationGuide review onClose={close} onStart={start} />)
  fireEvent.click(screen.getByRole('button', { name: /편집으로 돌아가기/ }))
  expect(close).toHaveBeenCalledOnce()
  expect(start).not.toHaveBeenCalled()
})

it('keeps manual navigation available when reduced motion disables automatic advance', () => {
  vi.useFakeTimers()
  vi.stubGlobal(
    'matchMedia',
    vi.fn(() => ({
      matches: true,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  )
  render(<SimulationGuide />)
  act(() => vi.advanceTimersByTime(15000))
  expect(screen.getByRole('heading', { name: /하고 싶은 일을/ })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '이전 안내' }))
  expect(screen.getByRole('heading', { name: /결과를 확인하고/ })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '다음 안내' }))
  expect(screen.getByRole('heading', { name: /하고 싶은 일을/ })).toBeInTheDocument()
})
it('continues after focus and puts five dots between the arrows without helper copy', () => {
  vi.useFakeTimers()
  render(<SimulationGuide />)
  expect(
    screen.queryByText(/알아두면 좋아요|5초마다|카드를 고르고 일정을 정하면/),
  ).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /일시정지|재생/ })).not.toBeInTheDocument()
  const navigation = screen.getByRole('navigation', { name: '안내 선택' })
  const labels = Array.from(navigation.querySelectorAll('button')).map((button) =>
    button.getAttribute('aria-label'),
  )
  expect(labels).toEqual([
    '이전 안내',
    '카드 고르기 안내로 이동',
    '기간 정하기 안내로 이동',
    '유형 정하기 안내로 이동',
    '카드 배치하기 안내로 이동',
    '결과 보기 안내로 이동',
    '다음 안내',
  ])
  act(() => screen.getByRole('button', { name: '다음 안내' }).focus())
  act(() => vi.advanceTimersByTime(5000))
  expect(screen.getByRole('heading', { name: /언제부터, 얼마나/ })).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '결과 보기 안내로 이동' }))
  expect(screen.getByRole('heading', { name: /결과를 확인하고/ })).toBeVisible()
})
