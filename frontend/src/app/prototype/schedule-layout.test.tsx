import { cleanup, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from './renderPrototype'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

afterEach(cleanup)
const months = Array.from({ length: 12 }, (_, i) =>
  `${2026 + Math.floor((8 + i) / 12)}-${String((8 + i) % 12 + 1).padStart(2, '0')}`)

it('shows compact month labels while preserving the full year in accessible names', () => {
  renderPrototype(<prototypeWindow.SimWhen picked={['hire']} liveMonths={months}
    plans={{ hire: { starts: [0], len: 5 } }} cardLabels={{ hire: '직원 채용' }} />)
  expect(screen.getByRole('button', { name: '2026-09 시작' })).toHaveTextContent(/^9$/)
  // BR-047 — 이미 칠해진 달도 다른 후보로 고를 수 있다.
  expect(screen.getByRole('button', { name: '2027-01 시작' })).toBeEnabled()
  expect(screen.getByRole('button', { name: '2027-08 시작' })).toBeEnabled()
})

it('keeps overlapping candidates and lets the duration grow past their gap', async () => {
  const next = vi.fn()
  renderPrototype(<prototypeWindow.SimWhen picked={['hire']} liveMonths={months}
    plans={{ hire: { starts: [4], len: 3 } }} cardLabels={{ hire: '직원 채용' }} onNext={next} />)
  await userEvent.click(screen.getByRole('button', { name: '2027-02 시작' }))
  expect(screen.getByText('직원 채용 · 후보 1')).toBeInTheDocument()
  expect(screen.getByText('직원 채용 · 후보 2')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'hire 기간 늘리기' }))
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  expect(next.mock.calls[0]?.[2]).toEqual({ hire: { starts: [4, 5], len: 4 } })
})

it('allows a run past the year and says that part is not calculated', async () => {
  renderPrototype(<prototypeWindow.SimWhen picked={['hire']} liveMonths={months}
    plans={{ hire: { starts: [], len: 3 } }} cardLabels={{ hire: '직원 채용' }} />)
  expect(screen.queryByText('1년 뒤 부분은 계산에 넣지 않아요')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '2027-08 시작' }))
  expect(screen.getByText('1년 뒤 부분은 계산에 넣지 않아요')).toBeInTheDocument()
})

it('delegation needs no start month and shows all twelve months as locked candidates', async () => {
  const next = vi.fn()
  renderPrototype(<prototypeWindow.SimWhen picked={['hire']} liveMonths={months}
    plans={{ hire: { starts: [], len: 2 } }} cardLabels={{ hire: '직원 채용' }} onNext={next} />)
  expect(screen.getByRole('button', { name: /카드 배치하러 가기/ })).toBeDisabled()
  await userEvent.click(screen.getByRole('button', { name: /알아서 정해주세요/ }))
  const candidates = months.map(m => screen.getByRole('button', { name: m + ' 후보' }))
  expect(candidates).toHaveLength(12)
  candidates.forEach(button => expect(button).toBeDisabled())
  await userEvent.click(screen.getByRole('button', { name: /카드 배치하러 가기/ }))
  expect(next.mock.calls[0]?.[1]).toEqual({ hire: true })
})
