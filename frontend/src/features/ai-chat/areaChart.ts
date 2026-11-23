import type { ChatAnswer } from './api'
import type { WhatIfChartData } from './whatIf'

type Series = WhatIfChartData['series'][number]
type SeriesKey = Series['key']

/**
 * 상권 차트 3종이 그릴 수 있는 모양인지 (Spec 2026-09-27-chat-agent-and-area-insights).
 * 어긋나면 그리지 않는다 — 틀린 막대보다 없는 편이 낫다. 이 kind 들의 `months` 는 x축 라벨이다.
 */
function seriesOk(chart: WhatIfChartData, keys: SeriesKey[]): boolean {
  return keys.every((key) => {
    const s = chart.series.find((one) => one.key === key)
    return (
      !!s &&
      s.values.length === chart.months.length &&
      s.values.every((v) => Number.isSafeInteger(v) && v >= 0)
    )
  })
}

function highlightOk(chart: WhatIfChartData): boolean {
  const h = chart.highlight
  return h == null || (Number.isInteger(h) && h >= 0 && h < chart.months.length)
}

export function drawableAreaRanking(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return (
    !!chart &&
    chart.kind === 'AREA_RANKING' &&
    chart.months.length > 0 &&
    seriesOk(chart, ['AREA_PER_STORE_SALES']) &&
    highlightOk(chart)
  )
}

export function drawableAreaTrend(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return (
    !!chart &&
    chart.kind === 'AREA_TREND' &&
    chart.months.length > 1 &&
    seriesOk(chart, ['AREA_PER_STORE_SALES', 'STORE_MONTHLY_SALES']) &&
    highlightOk(chart)
  )
}

export function drawableAreaExpansion(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return (
    !!chart &&
    chart.kind === 'AREA_EXPANSION' &&
    chart.months.length > 0 &&
    seriesOk(chart, ['AREA_PER_STORE_SALES', 'AREA_STORE_COUNT']) &&
    highlightOk(chart)
  )
}

export function drawableAreaChart(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return drawableAreaRanking(chart) || drawableAreaTrend(chart) || drawableAreaExpansion(chart)
}

export function seriesOf(chart: WhatIfChartData, key: SeriesKey): Series {
  return chart.series.find((s) => s.key === key)!
}

/** 지표 값 하나. 없거나 숫자가 아니면 null — 화면이 대신 만들지 않는다. */
export function metricOf(metrics: ChatAnswer['metrics'] | undefined, code: string): number | null {
  const value = metrics?.find((m) => m.code === code)?.value
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}

/**
 * 변화율 지표를 "+13.8%" 로 적는다. 서버는 값에 크기만 두고 방향은 라벨에 둔다
 * ("…늘어난 비율" / "…줄어든 비율" / "변화 없음") — 부호는 라벨에서 읽고, 값은 받은 그대로다.
 */
export function changeOf(
  metrics: ChatAnswer['metrics'] | undefined,
  code: string,
): { text: string; direction: 'UP' | 'DOWN' | 'FLAT' | null } | null {
  const metric = metrics?.find((m) => m.code === code)
  if (!metric || !Number.isFinite(metric.value)) return null
  const direction = metric.label.includes('늘어난 비율')
    ? 'UP'
    : metric.label.includes('줄어든 비율')
      ? 'DOWN'
      : metric.label.includes('변화 없음')
        ? 'FLAT'
        : null
  const size = Math.abs(metric.value).toLocaleString('ko-KR', { maximumFractionDigits: 10 })
  return { text: `${direction === 'UP' ? '+' : direction === 'DOWN' ? '-' : ''}${size}%`, direction }
}
