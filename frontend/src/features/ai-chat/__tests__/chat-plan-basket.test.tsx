import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { ChatAnswer } from '../api'
import { CollectCard, type Collect } from '../CollectCard'
import { WhatIfChart } from '../WhatIfChart'
import { draftSummary } from '../whatIf'

// 챗봇 계획 바구니 (Spec 2026-09-27-chat-plan-basket 화면 1~3).
// 표시 값은 서버가 실은 값 그대로다 — 화면은 금액을 다시 만들지 않는다.

type Chart = NonNullable<ChatAnswer['chart']>
type Item = NonNullable<Collect['items']>[number]
type Action = NonNullable<ChatAnswer['actions']>[number]

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function reducedMotion(matches: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: matches && query.includes('reduce'),
    media: query,
    addEventListener() {},
    removeEventListener() {},
  }))
}

const hire: Item = {
  title: '직원 채용',
  presetId: 'hire-employee',
  amount: 1_200_000,
  startMonth: '2026-12',
  durationMonths: null,
  missing: [],
}
const rental: Item = {
  title: '장비 렌탈',
  presetId: 'rent-equipment',
  amount: null,
  startMonth: '2026-12',
  durationMonths: 6,
  missing: ['AMOUNT'],
}
/** 서버처럼 최상위 필드는 초점 원소(빠진 게 있는 첫 원소, 없으면 마지막 원소)다. */
const basket = (items: Item[]): Collect => {
  const focus = items.find((item) => item.missing.length > 0) ?? items[items.length - 1]!
  return { tool: 'WHAT_IF_SIMULATE', ...focus, items }
}
const row = (n: number) => document.querySelector(`[data-plan="${n}"]`) as HTMLElement
const slotIn = (n: number, key: string) => row(n).querySelector(`[data-slot="${key}"]`)!

it('lists each plan on its own row with four slots and emphasizes the plan the server is asking about', () => {
  render(<CollectCard collect={basket([hire, rental])} />)
  expect(screen.getByText('가정 계산')).toBeInTheDocument()
  expect(screen.getByText('계획 2개를 모으는 중이에요')).toBeInTheDocument()
  expect(screen.getAllByRole('listitem', { name: /^계획 \d/ })).toHaveLength(2)

  expect(row(1)).toHaveAccessibleName('계획 1 「직원 채용」')
  expect(row(1)).not.toHaveAttribute('data-focus')
  expect(row(1)).toHaveTextContent('✓ 다 모였어요')
  expect(slotIn(1, 'WHAT')).toHaveTextContent('✓무엇직원 채용')
  expect(slotIn(1, 'AMOUNT')).toHaveTextContent('120만원')
  expect(slotIn(1, 'START_MONTH')).toHaveTextContent('2026년 12월')
  expect(slotIn(1, 'DURATION')).toHaveTextContent('끝까지(선택)')
  expect(row(1).querySelector('[data-first]')).toBeNull()

  expect(row(2)).toHaveAttribute('data-focus', 'true')
  expect(row(2)).toHaveAttribute('aria-current', 'step')
  expect(row(2)).toHaveTextContent('지금 물어보는 중')
  expect(slotIn(2, 'AMOUNT')).toHaveAttribute('data-state', 'asking')
  expect(slotIn(2, 'AMOUNT')).toHaveAttribute('data-first', 'true')
  expect(slotIn(2, 'AMOUNT')).toHaveTextContent('물어보는 중')
  expect(slotIn(2, 'DURATION')).toHaveTextContent('6개월')
  // 한 카드 안에 강조는 하나뿐이다.
  expect(document.querySelectorAll('[data-first]')).toHaveLength(1)
})

it('emphasizes only the first plan with something missing, and says so when all plans are collected', () => {
  const asking = { ...hire, amount: null, missing: ['AMOUNT' as const] }
  const { unmount } = render(<CollectCard collect={basket([asking, rental])} />)
  expect(row(1)).toHaveAttribute('data-focus', 'true')
  expect(row(2)).not.toHaveAttribute('data-focus')
  expect(row(2)).toHaveTextContent('다음에 물어봐요')
  expect(slotIn(2, 'AMOUNT')).toHaveAttribute('data-state', 'asking')
  expect(slotIn(2, 'AMOUNT')).not.toHaveAttribute('data-first')
  unmount()

  render(<CollectCard collect={basket([hire, { ...rental, amount: 300_000, missing: [] }])} />)
  expect(screen.getByText('계획 2개 조건이 다 모였어요 · 저장하지 않고 계산했어요')).toBeInTheDocument()
  expect(document.querySelector('[data-focus]')).toBeNull()
  expect(document.querySelector('[data-first]')).toBeNull()
  expect(slotIn(2, 'AMOUNT')).toHaveTextContent('30만원')
})

it('animates the newly added plan and the newly filled slot compared with the previous turn', () => {
  reducedMotion(false)
  // 앞 턴은 계획 하나(옛 모양 — items 없음)였다.
  const previous: Collect = { tool: 'WHAT_IF_SIMULATE', ...hire }
  const { unmount } = render(<CollectCard collect={basket([hire, rental])} previous={previous} />)
  expect(row(1)).not.toHaveClass('lfc-rise')
  expect(slotIn(1, 'AMOUNT')).not.toHaveClass('lfc-slot-in')
  expect(row(2)).toHaveClass('lfc-rise')
  unmount()

  // 다음 턴에 장비 렌탈 금액이 채워졌다 — 그 칸만 움직인다.
  render(
    <CollectCard
      collect={basket([hire, { ...rental, amount: 300_000, missing: [] }])}
      previous={basket([hire, rental])}
    />,
  )
  expect(row(2)).not.toHaveClass('lfc-rise')
  expect(slotIn(2, 'AMOUNT')).toHaveClass('lfc-slot-in')
  expect(slotIn(2, 'WHAT')).not.toHaveClass('lfc-slot-in')
  expect(slotIn(1, 'AMOUNT')).not.toHaveClass('lfc-slot-in')
})

it('adds no animation classes to the plan rows under prefers-reduced-motion', () => {
  reducedMotion(true)
  const { container } = render(
    <CollectCard collect={basket([hire, rental])} previous={{ tool: 'WHAT_IF_SIMULATE', ...hire }} />,
  )
  expect(container.querySelectorAll('[class*="lfc-"]')).toHaveLength(0)
  expect(row(2)).toHaveAttribute('data-focus', 'true')
})

it('keeps the single-plan card when items has one element or is missing', () => {
  const single: Collect = { tool: 'WHAT_IF_SIMULATE', ...rental }
  for (const collect of [single, { ...single, items: [rental] }, { ...single, items: [] }]) {
    const { unmount } = render(<CollectCard collect={collect} />)
    expect(document.querySelector('[data-plan]')).toBeNull()
    expect(screen.getByText('조건을 모으는 중이에요')).toBeInTheDocument()
    expect(document.querySelector('[data-slot="AMOUNT"]')).toHaveAttribute('data-first', 'true')
    unmount()
  }
})

it('writes the server series label for the combined plan line in the legend and the end label', () => {
  const months = Array.from({ length: 12 }, (_, i) => new Date(Date.UTC(2026, 9 + i, 1)).toISOString().slice(0, 7))
  const chart: Chart = {
    kind: 'MONTHLY_BALANCE',
    months,
    series: [
      { key: 'BASELINE', label: '지금 그대로', values: months.map((_, i) => 30_000_000 + i * 100_000) },
      { key: 'PLAN', label: '계획 2개 함께', values: months.map((_, i) => 30_000_000 - i * 1_500_000) },
    ],
    reserve: 5_000_000,
    highlight: null,
  }
  const { container } = render(<WhatIfChart chart={chart} startMonth="2026-12" />)
  const figure = container.querySelector('figure')!
  expect(within(figure.querySelector('figcaption')!).getByText('계획 2개 함께')).toBeInTheDocument()
  expect(container.querySelector('[data-end="PLAN"]')).toHaveTextContent('계획 2개 함께')
  expect(figure).not.toHaveTextContent('이 계획')
})

it('lists every plan compactly under the open-simulation button, with a shared start month once', () => {
  const action = (items: Action['payload']['items']): Action => ({
    type: 'OPEN_SIMULATION',
    label: '이 조건 그대로 시뮬레이션 열기',
    payload: { ...items![0]!, items },
  })
  const plan = (title: string, amount: number, startMonth: string, durationMonths: number | null = null) => ({
    presetId: null,
    title,
    amount,
    startMonth,
    durationMonths,
  })
  expect(draftSummary(action([plan('직원 채용', 1_200_000, '2026-12'), plan('장비 렌탈', 300_000, '2026-12')]))).toBe(
    '「직원 채용」 120만원 · 「장비 렌탈」 30만원 · 2026년 12월부터',
  )
  expect(
    draftSummary(action([plan('직원 채용', 1_200_000, '2026-12'), plan('장비 렌탈', 300_000, '2027-01', 6)])),
  ).toBe('「직원 채용」 120만원 2026년 12월부터 · 「장비 렌탈」 30만원 2027년 1월부터 6개월')
  // 한 원소·옛 응답은 지금 문장 그대로.
  const one = plan('직원 채용', 1_200_000, '2026-12', 10)
  expect(draftSummary(action([one]))).toBe('「직원 채용」 · 120만원 · 2026년 12월부터 · 10개월')
  expect(draftSummary({ ...action([one]), payload: one })).toBe('「직원 채용」 · 120만원 · 2026년 12월부터 · 10개월')
})
