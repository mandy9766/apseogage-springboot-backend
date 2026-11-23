import { useState } from 'react'
import { monthLabel } from '../dashboard/model'
import { formatWon } from '@/shared/lib/money'
import { manwon } from '@/features/twin/model'
import type { ComparisonMonth } from './model'

/** SVG geometry only. All financial values have already been calculated by the engine. */
export function ComparisonChart({
  months,
  selectedMonth,
  onSelect,
  showBaseline,
}: {
  months: Pick<ComparisonMonth, 'month' | 'plan' | 'baseline' | 'actual'>[]
  selectedMonth: string
  onSelect: (month: string) => void
  showBaseline: boolean
}) {
  const [focusedMonth, setFocusedMonth] = useState<string | null>(null)
  const values = months.flatMap((m) => [
    m.plan.netCashFlow,
    ...(m.actual === null ? [] : [m.actual]),
    ...(showBaseline ? [m.baseline.netCashFlow] : []),
  ])
  const min = Math.min(...values),
    max = Math.max(...values)
  const pad = (max - min) * 0.12 || 1_000_000
  const hi = max + pad,
    lo = min - pad
  const x = (i: number) => (i + 0.5) * (1180 / months.length)
  const y = (value: number) => ((hi - value) / (hi - lo)) * 240
  const ticks = min === max ? [min] : [min, (min + max) / 2, max]
  const lowest = Math.min(...months.map((month) => month.plan.netCashFlow))
  const lowIndex = months.findIndex((month) => month.plan.netCashFlow === lowest)
  const series = (kind: 'plan' | 'actual' | 'baseline') => {
    let connected = false
    return months
      .map((m, i) => {
        const value = kind === 'actual' ? m.actual : m[kind].netCashFlow
        if (value === null) {
          connected = false
          return ''
        }
        const point = `${connected ? 'L' : 'M'}${x(i)},${y(value)}`
        connected = true
        return point
      })
      .join(' ')
  }
  return (
    <div
      className="rc-chart-scroll"
      role="region"
      aria-label="월별 비교 그래프 스크롤"
      tabIndex={0}
    >
      <div className="rc-chart-plot">
        <svg
          viewBox="0 0 1180 240"
          preserveAspectRatio="none"
          role="img"
          aria-label="월별 순현금흐름 · 전년도 실제와 현재 계획 비교"
        >
          <title>월별 순현금흐름 비교</title>
          <desc>
            같은 12개 월 위치에 실제와 예측을 구분합니다. 월 버튼 또는 숫자 표로 정확한 금액을
            확인하세요.
          </desc>
          {ticks.map((value, i) => (
            <g key={i}>
              <line x1="0" x2="1180" y1={y(value)} y2={y(value)} stroke="#eeece7" />
              <text x="1178" y={y(value) - 5} textAnchor="end" fontSize="9" fill="#aaa69f">
                {Math.round(value / 10_000).toLocaleString('ko-KR')}
              </text>
            </g>
          ))}
          {lo <= 0 && hi >= 0 && (
            <line x1="0" x2="1180" y1={y(0)} y2={y(0)} stroke="#87817a" strokeDasharray="3 4" />
          )}
          <path
            d={`${series('plan')} L${x(months.length - 1)},240 L${x(0)},240 Z`}
            fill="#e8442c"
            opacity=".09"
          />
          <path
            data-series="actual"
            d={series('actual')}
            fill="none"
            stroke="#9a9791"
            strokeWidth="2"
            strokeDasharray="6 5"
            vectorEffect="non-scaling-stroke"
          />
          {showBaseline && (
            <path
              data-series="baseline"
              d={series('baseline')}
              fill="none"
              stroke="#171514"
              strokeWidth="1.5"
              strokeDasharray="2 4"
              vectorEffect="non-scaling-stroke"
            />
          )}
          <path
            data-series="plan"
            d={series('plan')}
            fill="none"
            stroke="#e8442c"
            strokeWidth="3"
            strokeLinejoin="round"
            vectorEffect="non-scaling-stroke"
          />
          {months.map((m, i) => (
            <g key={m.month}>
              <circle
                cx={x(i)}
                cy={y(m.plan.netCashFlow)}
                r={i === lowIndex ? 6 : 4}
                fill="#e8442c"
                stroke="#e8442c"
                strokeWidth="2"
                vectorEffect="non-scaling-stroke"
              />
            </g>
          ))}
        </svg>
        <div className="rc-month-buttons" role="group" aria-label="비교할 월 선택">
          {months.map((m, i) => (
            <button
              type="button"
              key={m.month}
              aria-label={`${monthLabel(m.month)} 상세 보기`}
              aria-pressed={m.month === selectedMonth}
              onFocus={() => setFocusedMonth(m.month)}
              onBlur={() => setFocusedMonth(null)}
              onClick={() => onSelect(m.month)}
            >
              <span className="rc-month-selected">
                {m.month === selectedMonth
                  ? '지금 보는 달'
                  : focusedMonth === m.month
                    ? '선택하기'
                    : ''}
              </span>
              {/* 만원 단위로 반올림해 적고, 정확한 원 단위는 title 로 남긴다 (사용자 승인). */}
              <span className="rc-month-value" title={formatWon(m.plan.netCashFlow)}>
                {manwon(m.plan.netCashFlow)}
              </span>
              {i === lowIndex && (
                <span className="rc-chart-low" style={{ top: y(lowest) - 38 }}>
                  순현금흐름 최저 {manwon(lowest)}
                </span>
              )}
              <span className="rc-month-label">{Number(m.month.slice(5))}월</span>
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}
