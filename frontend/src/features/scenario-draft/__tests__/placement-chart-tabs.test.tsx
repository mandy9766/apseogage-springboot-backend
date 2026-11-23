import { cleanup, fireEvent, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { renderPrototype } from '@/app/prototype/renderPrototype'
import { prototypeWindow } from '@/shared/lib/prototype-runtime'

/** 카드 배치 그래프 탭 — 통장 잔액 · 매출 · 현금 유보 (Spec 2026-09-27 placement-chart-tabs). */
const months = Array.from({ length: 12 }, (_, i) =>
  `${2026 + Math.floor((8 + i) / 12)}-${String(((8 + i) % 12) + 1).padStart(2, '0')}`)
const rows = months.map((month, i) => ({
  month,
  endingBalance: 20_000_000 + i * 100_000,
  netCashFlow: i === 4 ? -1_000_000 : 1_500_000,
  baselineRevenue: 24_000_000,
  plannedRevenue: i >= 3 && i < 6 ? 25_200_000 : 24_000_000,
}))
const goals = months.map((month, i) => ({ month, targetBalance: 450_000, shortfall: i === 4 ? 1_450_000 : 0 }))
afterEach(() => { cleanup(); vi.restoreAllMocks() })

const place = (live: Record<string, unknown>, extra: Record<string, unknown> = {}) =>
  renderPrototype(<prototypeWindow.SimPlace picked={['card_live']} spans={{ card_live: [1, 2] }}
    plans={{ card_live: { starts: [1], len: 2 } }} pct={30} {...extra}
    live={{ monthly: rows, goals, labels: { card_live: '광고' }, locks: {}, ...live }} />)

const tab = (name: string) => screen.getByRole('tab', { name })

it('shows three tabs on the live board and keeps the balance bars as the default', () => {
  place({})
  expect(tab('통장 잔액')).toHaveAttribute('aria-selected', 'true')
  expect(tab('매출')).toHaveAttribute('aria-selected', 'false')
  expect(tab('현금 유보')).toBeInTheDocument()
  expect(screen.getByText('달마다 통장에 남는 돈')).toBeVisible()
  expect(screen.getByRole('img', { name: /2026년 9월 · 예상 잔액/ })).toBeInTheDocument()
})

it('draws planned against baseline revenue and states the yearly total and lift', async () => {
  place({})
  await userEvent.click(tab('매출'))
  expect(screen.getByText('달마다 매출')).toBeVisible()
  // 3달 × 120만 = 360만 증가, 1년 합계 = 2,400만 × 12 + 360만
  expect(screen.getByText('1년 매출 29,160만원 · 기본 예상보다 +360만원')).toBeVisible()
  const chart = screen.getByRole('group', { name: '월별 계획 매출 그래프' })
  expect(within(chart).getByText('이 배치의 매출')).toBeVisible()
  expect(within(chart).getByText('기본 예상 매출')).toBeVisible()
  expect(chart.querySelector('[data-series="primary"]')!.getAttribute('points')!.split(' ')).toHaveLength(12)
  expect(chart.querySelector('[data-series="reference"]')!.getAttribute('points')!.split(' ')).toHaveLength(12)
  expect(within(chart).getByRole('img', { name: '12월 · 이 배치의 매출 2,520만원 · 기본 예상 매출 2,400만원' })).toBeInTheDocument()
  // 잔액 막대는 그리지 않는다
  expect(screen.queryByRole('img', { name: /예상 잔액/ })).not.toBeInTheDocument()
})

it('marks only the months that missed the reserve target and counts the met months', async () => {
  place({})
  await userEvent.click(tab('현금 유보'))
  expect(screen.getByText('그 달 들어온 돈 − 나간 돈이에요 · 12달 중 11달 목표 달성')).toBeVisible()
  const chart = screen.getByRole('group', { name: '월별 현금 유보 그래프' })
  const flagged = chart.querySelectorAll('[data-flag="true"]')
  expect(flagged).toHaveLength(1)
  expect(within(chart).getByText('목표 −145만')).toBeVisible()
  expect(within(chart).getByRole('img', { name: '2027년 1월 · 그 달 남긴 돈 -100만원 · 남기려는 목표 45만원 · 목표 −145만' })).toBeInTheDocument()
  expect(within(chart).getByText('0')).toBeInTheDocument()
})

it('shows a hover tooltip for the month under the pointer', async () => {
  place({})
  await userEvent.click(tab('현금 유보'))
  const chart = screen.getByRole('group', { name: '월별 현금 유보 그래프' })
  fireEvent.mouseEnter(within(chart).getByRole('img', { name: /^10월 · / }))
  expect(within(chart).getByRole('tooltip')).toHaveTextContent('10월그 달 남긴 돈 150만원남기려는 목표 45만원')
})

it('does not draw a zero revenue line when the denominator is missing', async () => {
  place({ monthly: rows.map((row) => ({ ...row, plannedRevenue: null, baselineRevenue: null })) })
  await userEvent.click(tab('매출'))
  expect(screen.getByText('매출 기준이 없어 보여 드릴 수 없어요.')).toBeVisible()
  expect(screen.queryByRole('group', { name: '월별 계획 매출 그래프' })).not.toBeInTheDocument()
})

it('without an operating type the reserve tab draws net cash only and asks for the type', async () => {
  place({ goals: undefined }, { type: 'MAX_REVENUE' })
  await userEvent.click(tab('현금 유보'))
  expect(screen.getByText('그 달 들어온 돈 − 나간 돈이에요 · 유형을 고르면 목표선이 보여요')).toBeVisible()
  const chart = screen.getByRole('group', { name: '월별 현금 유보 그래프' })
  expect(chart.querySelector('[data-series="reference"]')).toBeNull()
  expect(chart.querySelectorAll('[data-flag="true"]')).toHaveLength(0)
})

const recs = {
  KEEP_RESERVE: { span: { card_live: [3, 4] }, locks: {} },
  MAX_REVENUE: { span: { card_live: [5, 6] }, locks: {} },
}

it('applying the max-revenue recommendation opens the revenue tab', async () => {
  place({ recs, onRecType: vi.fn() })
  await userEvent.click(screen.getByRole('button', { name: /1년 매출이 가장 많아지게/ }))
  expect(tab('매출')).toHaveAttribute('aria-selected', 'true')
})

it('applying the keep-reserve recommendation opens the reserve tab', async () => {
  place({ recs, onRecType: vi.fn() })
  await userEvent.click(screen.getByRole('button', { name: /순현금흐름의 30%를 최대한 남기게/ }))
  expect(tab('현금 유보')).toHaveAttribute('aria-selected', 'true')
})

it('once the owner picks a tab, applying a recommendation no longer moves it', async () => {
  place({ recs, onRecType: vi.fn() })
  await userEvent.click(tab('통장 잔액'))
  await userEvent.click(screen.getByRole('button', { name: /1년 매출이 가장 많아지게/ }))
  expect(tab('통장 잔액')).toHaveAttribute('aria-selected', 'true')
})

it('the offline prototype board has no chart tabs', () => {
  renderPrototype(<prototypeWindow.SimPlace picked={['직원 채용']} />)
  expect(screen.queryByRole('tablist', { name: '그래프 종류' })).not.toBeInTheDocument()
})
