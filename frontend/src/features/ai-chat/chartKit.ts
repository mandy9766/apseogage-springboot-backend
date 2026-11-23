import { useState } from 'react'
import { eokManwon, manwon } from '@/features/twin/model'

/**
 * 챗봇 그래프 공용 눈금·움직임 (Spec 2026-09-27-chat-agent-and-area-insights 화면 1·2).
 *
 * 눈금은 좌표를 읽기 위한 자(尺)일 뿐 금융 수치가 아니다. 그래프가 보여 주는 금액은 전부
 * 서버 배열·지표 값이다 — 여기서는 그 값이 들어갈 칸을 나눌 뿐이다.
 */

/** 움직임을 줄이라고 한 사람에게는 처음부터 다 그려진 그림을 보인다. */
export function useReducedMotion(): boolean {
  const [reduced] = useState(
    () => !!window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches,
  )
  return reduced
}

/**
 * lo~hi 를 1·2·2.5·5 × 10ⁿ 간격 눈금으로 나눈다. 축 범위는 눈금 끝으로 넓힌다.
 * 눈금 4~6개 중 빈 여백이 가장 적은 것을 고른다 — 선이 한쪽에 눌려 보이지 않게.
 */
export function niceScale(low: number, high: number) {
  const pad = high > low ? 0 : Math.max(Math.abs(high) * 0.1, 1_000_000)
  const lo = low - pad
  const hi = high + pad
  const scales = [4, 5, 6].map((count) => {
    const raw = (hi - lo) / count
    const power = 10 ** Math.floor(Math.log10(raw))
    const step = ([1, 2, 2.5, 5, 10].find((m) => m * power >= raw) ?? 10) * power
    const min = Math.floor(lo / step) * step
    const max = Math.ceil(hi / step) * step
    const ticks: number[] = []
    for (let v = min; v <= max + step / 2; v += step) ticks.push(Math.round(v))
    return { min, max, ticks }
  })
  return scales.reduce((best, s) => (s.max - s.min < best.max - best.min ? s : best))
}

/** 그래프 주석의 금액 — 1억 이상은 "2억4000만원", 그 아래는 "3,110만원". 값은 받은 그대로다. */
export function chartWon(value: number | null | undefined): string {
  return value != null && Math.abs(value) >= 100_000_000 ? eokManwon(value) : manwon(value)
}

/** 축 눈금 글자 — 억 이상은 "1.2억", 그 아래는 "3,000만". */
export function axisLabel(value: number): string {
  if (value === 0) return '0'
  const abs = Math.abs(value)
  const sign = value < 0 ? '-' : ''
  if (abs >= 100_000_000) return `${sign}${Number((abs / 100_000_000).toFixed(2))}억`
  return `${sign}${Math.round(abs / 10_000).toLocaleString('ko-KR')}만`
}

/** "2025년 1분기" 처럼 긴 x축 라벨은 두 줄로 나눈다. */
export function splitLabel(label: string): [string, string | null] {
  const match = /^(\d{4}년)\s+(.+)$/.exec(label)
  return match ? [match[2]!, match[1]!] : [label, null]
}

/** 두 끝 라벨이 겹치지 않게 세로로 벌린다. */
export function spreadLabels(ys: number[], gap: number, top: number, bottom: number): number[] {
  const order = ys.map((y, i) => ({ y, i })).sort((a, b) => a.y - b.y)
  for (let k = 1; k < order.length; k++) {
    if (order[k]!.y - order[k - 1]!.y < gap) order[k]!.y = order[k - 1]!.y + gap
  }
  const overflow = order.length ? order[order.length - 1]!.y - bottom : 0
  if (overflow > 0) order.forEach((o) => (o.y -= overflow))
  if (order.length && order[0]!.y < top) {
    const shift = top - order[0]!.y
    order.forEach((o) => (o.y += shift))
  }
  const out = [...ys]
  order.forEach((o) => (out[o.i] = o.y))
  return out
}

export const CHART_FONT = "var(--font-ui), 'Pretendard Variable', Pretendard, sans-serif"
export const NUM_FONT = "var(--font-num), 'Pretendard Variable', Pretendard, sans-serif"
