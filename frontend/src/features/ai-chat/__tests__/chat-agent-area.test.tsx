import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { ChatAnswer } from '../api'
import { AreaExpansionChart, AreaRankingChart, AreaTrendChart } from '../AreaCharts'
import {
  drawableAreaChart,
  drawableAreaExpansion,
  drawableAreaRanking,
  drawableAreaTrend,
} from '../areaChart'
import { CollectCard, type Collect } from '../CollectCard'
import { StartMonthChart } from '../StartMonthChart'
import { WhatIfChart } from '../WhatIfChart'

// 상권 차트 3종·모은 조건 카드·그래프 연출 (Spec 2026-09-27-chat-agent-and-area-insights 화면 1~3).
// 표시 값은 차트 배열·지표 그대로다 — 화면이 새 숫자를 만들지 않는다.

type Chart = NonNullable<ChatAnswer['chart']>
type Metric = ChatAnswer['metrics'][number]

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const period = { from: '2025-10-01', to: '2025-12-31' }
const metric = (code: string, value: number, unit: Metric['unit'] = 'KRW', label = code): Metric => ({
  code,
  label,
  value,
  unit,
  period,
  sourceIds: ['src_area'],
  cited: true,
})

const dongs = ['역삼2동', '대치4동', '역삼1동', '논현1동', '신사동']
const ranking: Chart = {
  kind: 'AREA_RANKING',
  months: dongs,
  series: [
    { key: 'AREA_PER_STORE_SALES', label: '점포당 월평균 매출', values: [52_000_000, 45_000_000, 38_000_000, 30_000_000, 21_000_000] },
  ],
  reserve: null,
  highlight: 2,
}
const rankingMetrics = [
  metric('AREA_RANK_POSITION', 3, 'COUNT'),
  metric('AREA_RANK_TOTAL', 22, 'COUNT'),
  metric('AREA_RANK_OUR_PER_STORE', 38_000_000),
  metric('AREA_RANK_TOP_PER_STORE', 52_000_000),
  metric('AREA_RANK_GU_AVERAGE', 33_000_000),
]
const quarters = ['2024년 3분기', '2024년 4분기', '2025년 1분기', '2025년 2분기', '2025년 3분기', '2025년 4분기']
const trend: Chart = {
  kind: 'AREA_TREND',
  months: quarters,
  series: [
    { key: 'AREA_PER_STORE_SALES', label: '동네 점포당 월평균', values: [29_000_000, 30_000_000, 31_000_000, 31_500_000, 32_000_000, 33_000_000] },
    { key: 'STORE_MONTHLY_SALES', label: '우리 가게 월평균', values: [24_000_000, 24_500_000, 25_000_000, 24_800_000, 25_100_000, 25_000_000] },
  ],
  reserve: null,
  highlight: null,
}
// 변화율은 값에 크기만, 방향은 라벨에 있다 (서버 AreaInsightAnswers).
const change = (code: string, size: number, direction: string) =>
  metric(code, size, 'PERCENT', `점포당 월평균 매출이 2024년 3분기보다 2025년 4분기에 ${direction}`)
const trendMetrics = [
  change('AREA_TREND_AREA_CHANGE', 13.8, '늘어난 비율'),
  change('AREA_TREND_STORE_CHANGE', 4.2, '늘어난 비율'),
  metric('AREA_TREND_AREA_LAST', 33_000_000),
  metric('AREA_TREND_STORE_LAST', 25_000_000),
  metric('AREA_TREND_QUARTERS', 6, 'COUNT'),
]
const expansion: Chart = {
  kind: 'AREA_EXPANSION',
  months: ['마포구 서교동', '성동구 성수1가1동', '송파구 잠실3동', '용산구 한남동', '종로구 삼청동', '우리 동네 역삼1동'],
  series: [
    { key: 'AREA_PER_STORE_SALES', label: '점포당 월평균 매출', values: [61_000_000, 55_000_000, 50_000_000, 47_000_000, 44_000_000, 38_000_000] },
    { key: 'AREA_STORE_COUNT', label: '경쟁 점포 수', values: [12, 9, 14, 7, 5, 31] },
  ],
  reserve: null,
  highlight: 5,
}
const expansionMetrics = [metric('AREA_EXPANSION_MEDIAN_STORE_COUNT', 15, 'COUNT')]

it('ranks the dongs in the given order, marks ours with the brand color and the rank badge from metrics', () => {
  render(<AreaRankingChart chart={ranking} metrics={rankingMetrics} />)
  expect(screen.getByTestId('rank-badge')).toHaveTextContent('22개 동 중3위')
  const rows = screen.getAllByRole('listitem')
  expect(rows.map((row) => row.textContent)).toEqual([
    '1역삼2동5,200만원',
    '2대치4동4,500만원',
    '3역삼1동우리 동네3,800만원',
    '4논현1동3,000만원',
    '5신사동2,100만원',
  ])
  expect(rows[2]).toHaveAttribute('data-highlight', 'true')
  expect(rows[2]!.querySelector('[data-bar]')).toHaveStyle({ background: '#E8442C' })
  expect(rows[0]!.querySelector('[data-bar]')).not.toHaveStyle({ background: '#E8442C' })
  expect(screen.getByText('구 평균').parentElement).toHaveTextContent('구 평균 3,300만원')
  expect(screen.getByText('1위').parentElement).toHaveTextContent('1위 5,200만원')
})

it('folds a long ranking to the top ten and our dong, and unfolds on demand', () => {
  const months = Array.from({ length: 22 }, (_, i) => `동${i + 1}`)
  const long: Chart = {
    ...ranking,
    months,
    series: [{ ...ranking.series[0]!, values: months.map((_, i) => 60_000_000 - i * 1_000_000) }],
    highlight: 17,
  }
  render(<AreaRankingChart chart={long} metrics={rankingMetrics} />)
  expect(screen.getAllByRole('listitem')).toHaveLength(11)
  expect(screen.getAllByRole('listitem').at(-1)).toHaveTextContent('18동18우리 동네')
  fireEvent.click(screen.getByRole('button', { name: '22개 동 모두 보기' }))
  expect(screen.getAllByRole('listitem')).toHaveLength(22)
})

it('draws the area and store lines over quarters with last-point labels and change chips from metrics', () => {
  render(<AreaTrendChart chart={trend} metrics={trendMetrics} />)
  const chart = screen.getByRole('img', { name: /분기별 동네 점포당 월평균 매출과 우리 가게/ })
  expect(chart.querySelector('[data-series="AREA_PER_STORE_SALES"]')).not.toBeNull()
  expect(chart.querySelector('[data-series="STORE_MONTHLY_SALES"]')).not.toBeNull()
  expect(chart.querySelector('[data-end="AREA_PER_STORE_SALES"]')).toHaveTextContent('동네 점포당 평균3,300만원')
  expect(chart.querySelector('[data-end="STORE_MONTHLY_SALES"]')).toHaveTextContent('우리 가게 월평균2,500만원')
  const chips = screen.getByTestId('trend-chips')
  expect(chips).toHaveTextContent('2024년 3분기 → 2025년 4분기')
  expect(chips).toHaveTextContent('동네 +13.8%')
  expect(chips).toHaveTextContent('우리 가게 +4.2%')
  // 분기 라벨은 두 줄(분기 · 해)로 적는다.
  expect(within(chart).getAllByText('3분기')).toHaveLength(2)
})

it('reads the direction from the metric label: a fall gets a minus sign, no change gets none', () => {
  render(<AreaTrendChart chart={trend} metrics={[change('AREA_TREND_STORE_CHANGE', 2.5, '줄어든 비율')]} />)
  const chips = screen.getByTestId('trend-chips')
  expect(chips).toHaveTextContent('우리 가게 -2.5%▼')
  // 서버가 보내지 않은 칩은 만들지 않는다.
  expect(chips).not.toHaveTextContent('동네')
  cleanup()
  render(<AreaTrendChart chart={trend} metrics={[change('AREA_TREND_AREA_CHANGE', 0, '변화 없음(비율)')]} />)
  expect(screen.getByTestId('trend-chips')).toHaveTextContent('동네 0%–')
})

it('lists the five expansion candidates with medals and competitor counts, our dong last as a muted reference', () => {
  render(<AreaExpansionChart chart={expansion} metrics={expansionMetrics} />)
  const rows = screen.getAllByRole('listitem')
  expect(rows).toHaveLength(6)
  expect(rows.slice(0, 5).map((row) => within(row).getByLabelText(/위$/).textContent)).toEqual(['1', '2', '3', '4', '5'])
  expect(rows[0]).toHaveTextContent('마포구 서교동6,100만원점포 12곳')
  expect(rows[5]).toHaveAttribute('data-highlight', 'true')
  expect(within(rows[5]!).getByLabelText('비교 기준')).toHaveTextContent('기준')
  expect(rows[5]).toHaveTextContent('우리 동네 역삼1동3,800만원점포 31곳')
  expect(screen.getByText(/중앙값\(15곳\) 이하인 동만 비교했어요/)).toBeInTheDocument()
})

it.each([
  ['a different kind', { ...ranking, kind: 'MONTHLY_BALANCE' as const }],
  ['a value count that differs from the labels', { ...ranking, months: dongs.slice(0, 4) }],
  ['a negative sales value', { ...ranking, series: [{ ...ranking.series[0]!, values: [1, 2, -3, 4, 5] }] }],
  ['a fractional value', { ...ranking, series: [{ ...ranking.series[0]!, values: [1, 2, 3.5, 4, 5] }] }],
  ['a highlight outside the labels', { ...ranking, highlight: 5 }],
  ['no sales series', { ...ranking, series: [{ ...ranking.series[0]!, key: 'PLAN' as const }] }],
])('rejects a ranking chart with %s', (_, chart) => {
  expect(drawableAreaRanking(chart)).toBe(false)
  expect(drawableAreaChart(chart)).toBe(false)
})

it('accepts the three well-formed area charts and rejects half-formed trend and expansion charts', () => {
  expect(drawableAreaRanking(ranking)).toBe(true)
  expect(drawableAreaTrend(trend)).toBe(true)
  expect(drawableAreaExpansion(expansion)).toBe(true)
  expect(drawableAreaTrend({ ...trend, series: [trend.series[0]!] })).toBe(false)
  expect(drawableAreaTrend({ ...trend, months: quarters.slice(0, 1), series: trend.series.map((s) => ({ ...s, values: s.values.slice(0, 1) })) })).toBe(false)
  expect(drawableAreaExpansion({ ...expansion, series: [expansion.series[0]!] })).toBe(false)
  expect(drawableAreaChart(null)).toBe(false)
})

// ── 모은 조건 카드 ──

const collect = (patch: Partial<Collect> = {}): Collect => ({
  tool: 'WHAT_IF_SIMULATE',
  title: '알바 채용',
  presetId: 'hire-part-timer',
  amount: null,
  startMonth: null,
  durationMonths: null,
  missing: ['AMOUNT', 'START_MONTH'],
  ...patch,
})
const slot = (key: string) => document.querySelector(`[data-slot="${key}"]`)!

it('shows filled slots with a check and value, and asks for the first missing one with emphasis', () => {
  render(<CollectCard collect={collect()} />)
  expect(screen.getByText('가정 계산')).toBeInTheDocument()
  expect(slot('WHAT')).toHaveAttribute('data-state', 'filled')
  expect(slot('WHAT')).toHaveTextContent('✓무엇알바 채용')
  expect(slot('AMOUNT')).toHaveAttribute('data-state', 'asking')
  expect(slot('AMOUNT')).toHaveAttribute('data-first', 'true')
  expect(slot('AMOUNT')).toHaveTextContent('물어보는 중')
  expect(slot('START_MONTH')).toHaveAttribute('data-state', 'asking')
  expect(slot('START_MONTH')).not.toHaveAttribute('data-first')
  expect(slot('DURATION')).toHaveTextContent('끝까지(선택)')
  expect(screen.getByText('조건을 모으는 중이에요')).toBeInTheDocument()
})

it('writes the amount in 만원, the month in words and the duration in months once everything is collected', () => {
  render(
    <CollectCard collect={collect({ amount: 1_200_000, startMonth: '2026-12', durationMonths: 10, missing: [] })} />,
  )
  expect(slot('AMOUNT')).toHaveTextContent('120만원')
  expect(slot('START_MONTH')).toHaveTextContent('2026년 12월')
  expect(slot('DURATION')).toHaveTextContent('10개월')
  expect(document.querySelector('[data-first]')).toBeNull()
  expect(screen.getByText(/조건이 다 모였어요/)).toBeInTheDocument()
})

it('lets the engine find the amount for a limit search and the month for a best-start search', () => {
  const { unmount } = render(
    <CollectCard collect={collect({ tool: 'WHAT_IF_LIMIT', startMonth: '2026-12', missing: [] })} />,
  )
  expect(screen.getByText('한도 찾기')).toBeInTheDocument()
  expect(slot('AMOUNT')).toHaveAttribute('data-state', 'engine')
  expect(slot('AMOUNT')).toHaveTextContent('엔진이 찾아요')
  expect(slot('START_MONTH')).toHaveTextContent('2026년 12월')
  unmount()
  // 한도 찾기에서 시작 달을 말하지 않으면 서버는 첫 달부터 본다 — 묻지 않는다.
  const noStart = render(<CollectCard collect={collect({ tool: 'WHAT_IF_LIMIT', missing: [] })} />)
  expect(slot('START_MONTH')).toHaveAttribute('data-state', 'optional')
  expect(slot('START_MONTH')).toHaveTextContent('첫 달부터(선택)')
  noStart.unmount()
  render(<CollectCard collect={collect({ tool: 'WHAT_IF_BEST_START', amount: 5_000_000, missing: [] })} />)
  expect(screen.getByText('가장 좋은 시작 달 찾기')).toBeInTheDocument()
  expect(slot('START_MONTH')).toHaveAttribute('data-state', 'engine')
  expect(slot('START_MONTH')).toHaveTextContent('엔진이 비교해요')
})

it('animates only the slots that became filled since the previous turn', () => {
  render(
    <CollectCard
      collect={collect({ amount: 1_200_000, missing: ['START_MONTH'] })}
      previous={collect()}
    />,
  )
  expect(slot('AMOUNT')).toHaveClass('lfc-slot-in')
  expect(slot('WHAT')).not.toHaveClass('lfc-slot-in')
  expect(slot('START_MONTH')).toHaveAttribute('data-first', 'true')
})

// ── 움직임을 줄이라고 하면 연출을 끈다 ──

function reducedMotion(matches: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: matches && query.includes('reduce'),
    media: query,
    addEventListener() {},
    removeEventListener() {},
  }))
}
const months12 = Array.from({ length: 12 }, (_, i) => new Date(Date.UTC(2026, 9 + i, 1)).toISOString().slice(0, 7))
const balance: Chart = {
  kind: 'MONTHLY_BALANCE',
  months: months12,
  series: [
    { key: 'BASELINE', label: '지금 그대로', values: months12.map((_, i) => 30_000_000 + i * 100_000) },
    { key: 'PLAN', label: '이 계획', values: months12.map((_, i) => 30_000_000 - i * 500_000) },
  ],
  reserve: 5_000_000,
  highlight: null,
}
const starts: Chart = {
  kind: 'START_MONTH_COMPARISON',
  months: months12,
  series: [{ key: 'PLAN_MIN_BY_START', label: '시작 달별 가장 적은 월말 잔액', values: months12.map((_, i) => i * 1_000_000) }],
  reserve: 500_000,
  highlight: null,
}
function everything() {
  return render(
    <>
      <WhatIfChart chart={balance} startMonth="2026-12" />
      <StartMonthChart chart={starts} />
      <AreaRankingChart chart={ranking} metrics={rankingMetrics} />
      <AreaTrendChart chart={trend} metrics={trendMetrics} />
      <AreaExpansionChart chart={expansion} metrics={expansionMetrics} />
      <CollectCard collect={collect({ amount: 1_200_000, missing: ['START_MONTH'] })} previous={collect()} />
    </>,
  )
}

it('draws lines in, grows bars and pops the pin when motion is allowed', () => {
  reducedMotion(false)
  const { container } = everything()
  expect(container.querySelector('[data-series="PLAN"]')).toHaveClass('lfc-draw')
  expect(container.querySelector('[data-series="PLAN"]')).toHaveAttribute('pathLength', '1')
  expect(container.querySelector('rect[data-month]')).toHaveClass('lfc-grow-up')
  expect(container.querySelector('[data-bar]')).toHaveClass('lfc-grow-x')
  expect(container.querySelector('.lfc-halo')).not.toBeNull()
  expect(container.querySelector('.lfc-pulse')).not.toBeNull()
})

it('renders every chart fully drawn without animation classes under prefers-reduced-motion', () => {
  reducedMotion(true)
  const { container } = everything()
  expect(container.querySelectorAll('[class*="lfc-"]')).toHaveLength(0)
  // 그림과 값은 그대로다.
  expect(container.querySelector('[data-pin="LOWEST"]')).toHaveTextContent('가장 빠듯한 달')
  expect(container.querySelectorAll('rect[data-month]')).toHaveLength(12)
})
