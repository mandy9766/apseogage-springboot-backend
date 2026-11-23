import type { Alert, AlertDetail } from './api'
export const won = (value: number) => value.toLocaleString('ko-KR') + '원'
export const percent = (value: number) => `${value > 0 ? '+' : ''}${Math.round(value * 1000) / 10}%`
export const alertDate = (value: string) =>
  new Date(value).toLocaleString('ko-KR', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
export const severityLabel = (value: Alert['severity']) =>
  value === 'CRITICAL' ? '긴급' : value === 'WARNING' ? '중요' : '참고'
export const metricLabel = (value: string) =>
  ({
    VERDICT: '판정',
    MINIMUM_MONTH_END_BALANCE: '최저 월말 잔액',
    CASH_GAP: '현금 부족 월',
    SALES_AMOUNT: '매출',
    MATERIAL_COST_RATIO: '재료비 비중',
    SETTLEMENT_AMOUNT: '정산 금액',
    SETTLEMENT_DELAY_DAYS: '정산 지연',
    RECURRING_COST: '고정비',
    EXPENSE_AMOUNT: '지출 금액',
    NET_CASHFLOW: '순현금흐름',
  })[value] ?? value
export function sourceValue(value: string | number | null, unit: string) {
  if (value === null) return '없음'
  if (unit === 'VERDICT')
    return (
      { SAFE: '안전', RESERVE_BREACH: '목표 잔액 미달', CASH_GAP: '현금 부족' }[String(value)] ??
      String(value)
    )
  if (typeof value === 'number' && unit === 'DAYS') return `${value}일`
  return typeof value === 'number' && unit === 'KRW'
    ? won(value)
    : typeof value === 'number' && unit === 'RATIO'
      ? percent(value)
      : String(value)
}
export function targetMessage(ref: AlertDetail['relatedRef']) {
  if (!ref) return null
  if (ref.available === false) return '관련 대상을 더 이상 확인할 수 없어요.'
  return ref.type === 'SIMULATION_RESULT'
    ? '관련 결과 상세 연결을 준비하고 있어요.'
    : '관련 대상 상세 연결을 준비하고 있어요.'
}

/** 탐지기가 비교한 기준을 문장으로 적는다. 탐지기 이름·버전 코드는 화면에 내지 않는다 (OQ-060). */
export function baselineSentence(window: string | undefined, samples: number | undefined) {
  const counted: Record<string, (n: string) => string> = {
    RECENT_4W_SAME_WEEKDAY: (n) => `최근 4주 같은 요일${n}과 비교했어요.`,
    PREVIOUS_28D_CATEGORY: (n) => `직전 28일 같은 분류 지출${n}과 비교했어요.`,
    PREVIOUS_28D_MERCHANT: (n) => `직전 28일 같은 거래처 출금${n}의 중앙값과 비교했어요.`,
  }
  const fixed: Record<string, string> = {
    PREVIOUS_CONFIRMED_VERSION: '이전에 확인한 금액과 비교했어요.',
    SETTLEMENT_DUE_DATE: '정산 예정일과 비교했어요.',
    SETTLEMENT_RECONCILIATION: '정산 예정액과 비교했어요.',
    PREMONTH_FROZEN_BASELINE: '달이 시작되기 전 예상과 비교했어요.',
    PREVIOUS_COMPLETE_MONTH: '지난달과 비교했어요.',
  }
  const count = samples != null ? ` ${samples}번` : ''
  if (window && counted[window]) return counted[window](count)
  if (window && fixed[window]) return fixed[window]
  return samples != null ? `평소 값 ${samples}번과 비교했어요.` : null
}
/** 비율 조건을 사장님 말로 적는다. 방향을 알 수 없으면 null 이고, 호출자가 기존 표기를 쓴다. */
export function ratioRuleSentence(operator: string, value: string | number) {
  const ratio = Number(value)
  const size = `${Math.round(Math.abs(ratio) * 1000) / 10}%`
  if (operator === 'LESS_THAN_OR_EQUAL' && ratio < 0) return `평소보다 ${size} 이상 줄면 알려드려요`
  if (operator === 'GREATER_THAN_OR_EQUAL' && ratio > 0)
    return `평소보다 ${size} 이상 늘면 알려드려요`
  return null
}
/** 이상 탐지 알림의 기본 라벨만 바꾼다. 다른 알림의 라벨(예: 최저 월말 잔액)은 그대로 둔다. */
export const amountLabel = (label: string, fallback: string) =>
  label === '비교 기준' ? '평소' : label === '현재 값' ? '이번' : `${fallback} · ${label}`

export function ruleValue(metric: string, value: string | number, unit: string) {
  if (unit === 'RATIO' && metric === 'MATERIAL_COST_RATIO') return `${percent(Number(value))}p`
  if (unit === 'RATIO' && metric === 'EXPENSE_AMOUNT') return `${value}배`
  return sourceValue(value, unit)
}

/** 판정 표본 한 점. Financial 이 근거 뒤에 "평소 YYYY-MM-DD"·"이번 YYYY-MM-DD" 로 싣는다 (Spec 2026-09-28-demo-summary-and-anomaly-chart). */
export type SeriesPoint = { current: boolean; date: string; amount: number }
const SERIES_LABEL = /^(평소|이번) (\d{4}-\d{2}-\d{2})$/
export const isSeriesLabel = (label: string) => SERIES_LABEL.test(label)
/** 근거에서 표본만 날짜 순서대로 꺼낸다. 이번 점이 없거나 평소 점이 하나도 없으면 빈 배열(옛 알림·다른 유형). */
export function seriesOf(evidence: { label: string; amount: number }[] | undefined): SeriesPoint[] {
  const points = (evidence ?? []).flatMap((item) => {
    const match = SERIES_LABEL.exec(item.label)
    return match ? [{ current: match[1] === '이번', date: match[2]!, amount: item.amount }] : []
  })
  return points.some((p) => p.current) && points.some((p) => !p.current) ? points : []
}
