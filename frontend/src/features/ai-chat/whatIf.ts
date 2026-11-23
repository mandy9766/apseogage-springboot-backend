import { manwon, monthLabel } from '@/features/twin/model'
import type { ChatAnswer } from './api'

export type WhatIfChartData = NonNullable<ChatAnswer['chart']>
type Action = NonNullable<ChatAnswer['actions']>[number]

/** 서버가 준 그래프가 그릴 수 있는 모양인지. 어긋나면 그리지 않는다 — 틀린 선보다 없는 편이 낫다. */
export function drawableChart(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return (
    !!chart &&
    // 한도 찾기(AMOUNT_LIMIT)도 같은 두 선이다 — 지금 그대로와 찾은 한도 금액 (Spec 2026-09-26-chat-explore-tools §B).
    (chart.kind === 'MONTHLY_BALANCE' || chart.kind === 'AMOUNT_LIMIT') &&
    chart.months.length > 1 &&
    chart.series.length > 0 &&
    chart.series.every(
      (s) => s.values.length === chart.months.length && s.values.every(Number.isSafeInteger),
    )
  )
}

/** 시작 달 비교 막대(START_MONTH_COMPARISON)로 그릴 수 있는 모양인지 (Spec 2026-09-26-chat-explore-tools §A). */
export function drawableStartChart(chart: ChatAnswer['chart']): chart is WhatIfChartData {
  return (
    !!chart &&
    chart.kind === 'START_MONTH_COMPARISON' &&
    chart.months.length > 0 &&
    chart.series.length === 1 &&
    chart.series[0]!.values.length === chart.months.length &&
    chart.series[0]!.values.every(Number.isSafeInteger)
  )
}

const startWords = (month: string) => `${month.slice(0, 4)}년 ${monthLabel(month)}부터`

/** 버튼 아래에 적는 초안 한 줄. 서버가 준 값만 적는다 (Spec 2026-09-26 §E). */
export function draftSummary(action: Action): string {
  const p = action.payload
  const items = p.items ?? []
  // 바구니의 계획이 둘 이상이면 계획마다 짧게 적고, 시작 달이 모두 같으면 끝에 한 번만 적는다
  // (Spec 2026-09-27-chat-plan-basket 화면 3).
  if (items.length >= 2) {
    const shared = items.every((item) => item.startMonth && item.startMonth === items[0]!.startMonth)
      ? items[0]!.startMonth
      : null
    const plans = items.map((item) =>
      [
        item.title ? `「${item.title}」` : '계획',
        item.amount != null ? manwon(item.amount) : null,
        !shared && item.startMonth ? startWords(item.startMonth) : null,
        item.durationMonths != null ? `${item.durationMonths}개월` : null,
      ]
        .filter(Boolean)
        .join(' '),
    )
    return [...plans, ...(shared ? [startWords(shared)] : [])].join(' · ')
  }
  const parts = [p.title ? `「${p.title}」` : '계획']
  if (p.amount != null) parts.push(manwon(p.amount))
  if (p.startMonth) parts.push(startWords(p.startMonth))
  if (p.durationMonths != null) parts.push(`${p.durationMonths}개월`)
  return parts.join(' · ')
}
