import { useState } from 'react'

/**
 * 카드 배치 그래프의 매출·현금 유보 탭 (Spec 2026-09-27 placement-chart-tabs).
 *
 * <p>잔액 막대와 <b>같은 자리</b>에 그리지만 축은 따로 잡는다. 잔액(쌓인 돈)·매출(번 돈)·순현금(그 달
 * 남긴 돈)은 크기가 달라 한 축에 겹치면 작은 쪽이 바닥에 붙는다 — 그래서 탭으로 나눈다.
 *
 * <p>값은 원 단위로 받아 만원으로 표시한다. {@code null} 은 그리지 않는다 — 0원 선을 만들지 않는다.
 */
export interface TrendPoint {
  /** 달 이름 (눈금 표시용) */
  label: string
  /** 주 선 값(원) */
  value: number
  /** 비교 점선 값(원). 없으면 점선을 그리지 않는다 */
  reference?: number | null
  /** 주의 표시 문구 (예: "목표 −320만"). 있으면 빨간 점과 함께 보인다 */
  flag?: string | null
}

const HEIGHT = 152
const WIDTH = 1200
const man = (won: number) => Math.round(won / 10_000)
const text = (won: number) => man(won).toLocaleString('ko-KR')

export function PlacementTrendChart({
  points,
  primaryLabel,
  referenceLabel,
  zeroLine = false,
  ariaLabel,
}: {
  points: TrendPoint[]
  primaryLabel: string
  referenceLabel?: string
  zeroLine?: boolean
  ariaLabel: string
}) {
  const [hover, setHover] = useState<number | null>(null)
  const hasReference = points.some((p) => typeof p.reference === 'number')
  const values = points.flatMap((p) => (typeof p.reference === 'number' ? [p.value, p.reference] : [p.value]))
  const low = Math.min(...values, ...(zeroLine ? [0] : []))
  const high = Math.max(...values, ...(zeroLine ? [0] : []))
  const pad = (high - low || Math.abs(high) || 1) * 0.14
  const top = high + pad
  const bottom = low - pad
  const y = (v: number) => ((top - v) / (top - bottom)) * HEIGHT
  const x = (k: number) => ((k + 0.5) / points.length) * WIDTH
  const line = (pick: (p: TrendPoint) => number | null | undefined) =>
    points
      .map((p, k) => [k, pick(p)] as const)
      .filter((pair): pair is readonly [number, number] => typeof pair[1] === 'number')
      .map(([k, v]) => x(k) + ',' + y(v))
      .join(' ')
  const shown = hover == null ? null : points[hover]!

  return (
    <div role="group" aria-label={ariaLabel}>
      <span style={{ display: 'flex', gap: 14, justifyContent: 'flex-end', marginTop: 8 }} className="trend-legend">
        <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6, font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-body)' }}>
          <span aria-hidden="true" style={{ width: 16, borderTop: '2px solid var(--ink-900)' }} />
          {primaryLabel}
        </span>
        {hasReference && referenceLabel ? (
          <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6, font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-body)' }}>
            <span aria-hidden="true" style={{ width: 16, borderTop: '2px dashed var(--ink-300)' }} />
            {referenceLabel}
          </span>
        ) : null}
      </span>
      <span style={{ position: 'relative', display: 'block', height: HEIGHT, marginTop: 26 }}>
        {zeroLine ? (
          <>
            <span aria-hidden="true" style={{ position: 'absolute', left: 0, right: 0, top: y(0), borderTop: '1px solid var(--line-strong)' }} />
            <span aria-hidden="true" style={{ position: 'absolute', left: 0, top: y(0) + 2, font: 'var(--fw-bold) 9px/1 var(--font-num)', color: 'var(--text-muted)' }}>0</span>
          </>
        ) : null}
        <svg
          aria-hidden="true"
          viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
          preserveAspectRatio="none"
          style={{ position: 'absolute', inset: 0, width: '100%', height: '100%', overflow: 'visible' }}
        >
          {hasReference ? (
            <polyline
              data-series="reference"
              points={line((p) => p.reference)}
              fill="none"
              stroke="var(--ink-300)"
              strokeWidth={2}
              strokeDasharray="6 5"
              vectorEffect="non-scaling-stroke"
            />
          ) : null}
          <polyline
            data-series="primary"
            points={line((p) => p.value)}
            fill="none"
            stroke="var(--ink-900)"
            strokeWidth={2}
            strokeLinejoin="round"
            vectorEffect="non-scaling-stroke"
          />
        </svg>
        {points.map((p, k) => (
          <span key={k}>
            <span
              aria-hidden="true"
              data-flag={p.flag ? 'true' : undefined}
              className="trend-marker"
              style={{
                position: 'absolute',
                left: `calc(${((k + 0.5) / points.length) * 100}% - 5px)`,
                top: y(p.value) - 5,
                width: 10,
                height: 10,
                borderRadius: 999,
                boxSizing: 'border-box',
                border: '2px solid var(--white)',
                background: p.flag ? '#D92D20' : 'var(--ink-900)',
              }}
            />
            {p.flag ? (
              <span
                style={{
                  position: 'absolute',
                  left: `${(k / points.length) * 100}%`,
                  width: `${100 / points.length}%`,
                  top: y(p.value) - 22,
                  textAlign: 'center',
                  whiteSpace: 'nowrap',
                  font: 'var(--fw-bold) 10px/1 var(--font-num)',
                  color: 'var(--text-title)',
                }}
              >
                {p.flag}
              </span>
            ) : null}
            {/* 달마다 넓은 누름·올림 자리. 점보다 크게 잡는다 */}
            <span
              role="img"
              tabIndex={0}
              aria-label={
                p.label + ' · ' + primaryLabel + ' ' + text(p.value) + '만원' +
                (typeof p.reference === 'number' && referenceLabel ? ' · ' + referenceLabel + ' ' + text(p.reference) + '만원' : '') +
                (p.flag ? ' · ' + p.flag : '')
              }
              onMouseEnter={() => setHover(k)}
              onMouseLeave={() => setHover(null)}
              onFocus={() => setHover(k)}
              onBlur={() => setHover(null)}
              style={{
                position: 'absolute',
                top: 0,
                bottom: 0,
                left: `${(k / points.length) * 100}%`,
                width: `${100 / points.length}%`,
                outline: 'none',
                background: hover === k ? 'rgba(23,21,20,.04)' : 'transparent',
              }}
            />
          </span>
        ))}
        {shown ? (
          <span
            role="tooltip"
            style={{
              position: 'absolute',
              top: -24,
              left: `${Math.min(80, Math.max(0, (hover! / points.length) * 100 - 4))}%`,
              padding: '8px 10px',
              borderRadius: 10,
              background: 'var(--white)',
              boxShadow: '0 6px 18px rgba(23,21,20,.14)',
              font: 'var(--fw-regular) 11px/1.5 var(--font-ui)',
              color: 'var(--text-body)',
              pointerEvents: 'none',
              whiteSpace: 'nowrap',
              zIndex: 4,
            }}
          >
            <strong style={{ color: 'var(--text-title)' }}>{shown.label}</strong>
            <br />
            {primaryLabel} {text(shown.value)}만원
            {typeof shown.reference === 'number' && referenceLabel ? (
              <>
                <br />
                {referenceLabel} {text(shown.reference)}만원
              </>
            ) : null}
            {shown.flag ? (
              <>
                <br />
                {shown.flag}
              </>
            ) : null}
          </span>
        ) : null}
      </span>
      <span style={{ display: 'grid', gridTemplateColumns: `repeat(${points.length}, 1fr)`, marginTop: 8, paddingTop: 8, borderTop: '1px solid var(--line-soft)' }}>
        {points.map((p, k) => (
          <span key={k} style={{ textAlign: 'center', whiteSpace: 'nowrap', font: 'var(--fw-regular) 11px/1.2 var(--font-num)', color: 'var(--text-muted)' }}>
            {p.label}
          </span>
        ))}
      </span>
    </div>
  )
}
